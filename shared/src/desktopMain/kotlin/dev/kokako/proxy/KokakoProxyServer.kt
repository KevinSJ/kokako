package dev.kokako.proxy

import dev.kokako.ca.CertificateAuthority
import dev.kokako.config.ConfigManager
import dev.kokako.encoding.ContentCodec
import dev.kokako.filter.HostExclusionMatcher
import dev.kokako.filter.ProxyWhitelistMatcher
import io.netty.bootstrap.Bootstrap
import io.netty.bootstrap.ServerBootstrap
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelFuture
import io.netty.channel.ChannelFutureListener
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.channel.ChannelInitializer
import io.netty.channel.ChannelOption
import io.netty.channel.EventLoopGroup
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioServerSocketChannel
import io.netty.channel.socket.nio.NioSocketChannel
import io.netty.handler.codec.http.DefaultFullHttpResponse
import io.netty.handler.codec.http.FullHttpRequest
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpMethod
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.HttpResponseStatus
import io.netty.handler.codec.http.HttpServerCodec
import io.netty.handler.codec.http.HttpVersion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.URI

/**
 * Self-contained Netty HTTP & HTTPS MITM Proxy Server.
 * Supports:
 * - Dynamic per-host TLS interception signed by Kokako Root CA
 * - Raw TCP passthrough for excluded hosts (`HostExclusionMatcher`) & filtered-out hosts
 * - WebSocket passthrough
 * - Built-in `mitm.it` / `kokako.ca` / `/ca.crt` Certificate Installation Portal
 */
class KokakoProxyServer(
    private val configManager: ConfigManager,
    private val ca: CertificateAuthority,
    private val pipeline: FlowPipeline,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bossGroup: EventLoopGroup? = null
    private var workerGroup: EventLoopGroup? = null
    internal var serverChannel: Channel? = null
        private set

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _boundPort = MutableStateFlow(0)
    val boundPort: StateFlow<Int> = _boundPort.asStateFlow()

    @Synchronized
    fun start(port: Int = configManager.config.value.proxyPort): Int {
        if (_isRunning.value) stop()

        val boss = NioEventLoopGroup(1)
        val worker = NioEventLoopGroup()
        bossGroup = boss
        workerGroup = worker

        val bootstrap =
            ServerBootstrap()
                .group(boss, worker)
                .channel(NioServerSocketChannel::class.java)
                .childOption(ChannelOption.AUTO_READ, true)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childHandler(
                    object : ChannelInitializer<SocketChannel>() {
                        override fun initChannel(ch: SocketChannel) {
                            ch.pipeline().addLast("codec", HttpServerCodec())
                            ch.pipeline().addLast("aggregator", HttpObjectAggregator(32 * 1024 * 1024))
                            ch.pipeline().addLast("frontend", ProxyFrontendHandler())
                        }
                    },
                )

        val channel = bootstrap.bind("0.0.0.0", port).sync().channel()
        val actualPort = (channel.localAddress() as InetSocketAddress).port
        serverChannel = channel
        _boundPort.value = actualPort
        _isRunning.value = true
        return actualPort
    }

    @Synchronized
    fun stop() {
        runCatching { serverChannel?.close()?.syncUninterruptibly() }
        runCatching { bossGroup?.shutdownGracefully()?.syncUninterruptibly() }
        runCatching { workerGroup?.shutdownGracefully()?.syncUninterruptibly() }
        serverChannel = null
        bossGroup = null
        workerGroup = null
        _isRunning.value = false
        _boundPort.value = 0
    }

    private inner class ProxyFrontendHandler : SimpleChannelInboundHandler<FullHttpRequest>() {
        override fun channelRead0(
            ctx: ChannelHandlerContext,
            msg: FullHttpRequest,
        ) {
            if (msg.method() == HttpMethod.CONNECT) {
                handleConnectTunnel(ctx, msg.uri())
                return
            }

            val hostHeader = msg.headers().get(HttpHeaderNames.HOST).orEmpty()
            val fullUrl = resolveHttpUrl(msg.uri(), "http", hostHeader)
            if (isPortalRequest(hostHeader, msg.uri(), allowPathFallback = true)) {
                serveCertPortal(ctx, msg.uri())
                return
            }

            dispatchHttpFlow(ctx, msg, fullUrl)
        }

        private fun handleConnectTunnel(
            ctx: ChannelHandlerContext,
            authority: String,
        ) {
            val (host, port) = parseAuthority(authority, 443)
            val cfg = configManager.config.value

            val isPortalHost = host.equals("mitm.it", ignoreCase = true) || host.equals("kokako.ca", ignoreCase = true)
            val excluded = !isPortalHost && HostExclusionMatcher.isExcluded(host, port, cfg.excludeHosts)
            val whitelisted = isPortalHost || ProxyWhitelistMatcher.shouldIntercept("https://$host:$port/", cfg.proxyFilters)

            if (excluded || !whitelisted) {
                establishRawTcpTunnel(ctx, host, port)
                return
            }

            // Pause reading until SSL pipeline is completely swapped in
            ctx.channel().config().isAutoRead = false
            scope.launch {
                val sslCtxResult = runCatching { ca.getSslContextForHost(host) }
                if (sslCtxResult.isFailure) {
                    sslCtxResult.exceptionOrNull()?.printStackTrace()
                    ctx.executor().execute {
                        val fail = DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.BAD_GATEWAY)
                        ctx.writeAndFlush(fail).addListener(ChannelFutureListener.CLOSE)
                    }
                    return@launch
                }
                val sslCtx = sslCtxResult.getOrThrow()
                ctx.executor().execute {
                    val established =
                        DefaultFullHttpResponse(
                            HttpVersion.HTTP_1_1,
                            HttpResponseStatus(200, "Connection Established"),
                        )
                    ctx.writeAndFlush(established).addListener(
                        ChannelFutureListener { future ->
                            if (!future.isSuccess) {
                                ctx.close()
                                return@ChannelFutureListener
                            }
                            val p = ctx.pipeline()
                            if (p.get("aggregator") != null) p.remove("aggregator")
                            if (p.get("codec") != null) p.remove("codec")
                            if (p.get("frontend") != null) p.remove("frontend")

                            p.addLast("ssl", sslCtx.newHandler(ctx.alloc()))
                            p.addLast("codec", HttpServerCodec())
                            p.addLast("aggregator", HttpObjectAggregator(32 * 1024 * 1024))
                            p.addLast("mitm", MitmHttpsHandler(host, port))
                            ctx.channel().config().isAutoRead = true
                            ctx.read()
                        },
                    )
                }
            }
        }

        private fun establishRawTcpTunnel(
            ctx: ChannelHandlerContext,
            host: String,
            port: Int,
        ) {
            ctx.channel().config().isAutoRead = false
            val outboundBootstrap =
                Bootstrap()
                    .group(ctx.channel().eventLoop())
                    .channel(NioSocketChannel::class.java)
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 15_000)
                    .handler(
                        object : ChannelInitializer<SocketChannel>() {
                            override fun initChannel(ch: SocketChannel) {
                                ch.pipeline().addLast(RelayHandler(ctx.channel()))
                            }
                        },
                    )

            outboundBootstrap.connect(host, port).addListener(
                ChannelFutureListener { future: ChannelFuture ->
                    if (!future.isSuccess) {
                        val fail = DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.BAD_GATEWAY)
                        ctx.writeAndFlush(fail).addListener(ChannelFutureListener.CLOSE)
                        return@ChannelFutureListener
                    }
                    val outbound = future.channel()
                    val ok =
                        DefaultFullHttpResponse(
                            HttpVersion.HTTP_1_1,
                            HttpResponseStatus(200, "Connection Established"),
                        )
                    ctx.writeAndFlush(ok).addListener(
                        ChannelFutureListener { writeFuture ->
                            if (!writeFuture.isSuccess) {
                                outbound.close()
                                ctx.close()
                                return@ChannelFutureListener
                            }
                            val p = ctx.pipeline()
                            if (p.get("aggregator") != null) p.remove("aggregator")
                            if (p.get("codec") != null) p.remove("codec")
                            if (p.get("frontend") != null) p.remove("frontend")
                            p.addLast("relay", RelayHandler(outbound))
                            ctx.channel().config().isAutoRead = true
                            ctx.read()
                        },
                    )
                },
            )
        }

        override fun exceptionCaught(
            ctx: ChannelHandlerContext,
            cause: Throwable,
        ) {
            ctx.close()
        }
    }

    private inner class MitmHttpsHandler(
        private val targetHost: String,
        private val targetPort: Int,
    ) : SimpleChannelInboundHandler<FullHttpRequest>() {
        override fun channelRead0(
            ctx: ChannelHandlerContext,
            msg: FullHttpRequest,
        ) {
            val hostHeader =
                msg.headers().get(HttpHeaderNames.HOST).orEmpty().ifBlank {
                    if (targetPort == 443) targetHost else "$targetHost:$targetPort"
                }
            if (isPortalRequest(hostHeader, msg.uri(), allowPathFallback = false)) {
                serveCertPortal(ctx, msg.uri())
                return
            }
            val fullUrl = resolveHttpUrl(msg.uri(), "https", hostHeader)
            dispatchHttpFlow(ctx, msg, fullUrl)
        }

        override fun exceptionCaught(
            ctx: ChannelHandlerContext,
            cause: Throwable,
        ) {
            ctx.close()
        }
    }

    private fun dispatchHttpFlow(
        ctx: ChannelHandlerContext,
        req: FullHttpRequest,
        fullUrl: String,
    ) {
        val method = req.method().name()
        val headers = linkedMapOf<String, String>()
        val rawHeaders = mutableListOf<dev.kokako.model.HeaderEntry>()
        req.headers().forEach { entry ->
            rawHeaders += dev.kokako.model.HeaderEntry(entry.key, entry.value)
            headers[entry.key] = entry.value
        }

        val rawBody = ByteArray(req.content().readableBytes())
        req.content().getBytes(req.content().readerIndex(), rawBody)
        val contentEncoding = headers.entries.firstOrNull { it.key.equals("Content-Encoding", true) }?.value
        val decodedBody = ContentCodec.decompress(rawBody, contentEncoding)
        val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value

        val remoteAddr =
            (ctx.channel().remoteAddress() as? InetSocketAddress)
                ?.address
                ?.hostAddress
                ?.removePrefix("::ffff:") ?: "127.0.0.1"

        val flowReq = FlowPipeline.buildFlowRequest(method, fullUrl, headers, decodedBody, contentType, rawHeaders)

        scope.launch {
            val result = pipeline.process(flowReq, clientAddress = remoteAddr)
            if (result.killed) {
                ctx.close()
                return@launch
            }

            val resp = result.flow.response
            val status = HttpResponseStatus.valueOf(resp.code.coerceIn(100, 599))
            val payloadBuf =
                if (resp.code == 204 || resp.code == 304) {
                    Unpooled.EMPTY_BUFFER
                } else {
                    Unpooled.wrappedBuffer(result.responseBytes)
                }
            val nettyResp = DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, payloadBuf)
            resp.allHeaders().forEach { (k, v) ->
                if (!k.equals("transfer-encoding", ignoreCase = true) && !k.equals("content-length", ignoreCase = true)) {
                    nettyResp.headers().add(k, v)
                }
            }
            if (resp.code != 204 && resp.code != 304) {
                nettyResp.headers().set(HttpHeaderNames.CONTENT_LENGTH, payloadBuf.readableBytes())
            }

            ctx.writeAndFlush(nettyResp).addListener(ChannelFutureListener.CLOSE)
        }
    }

    companion object {
        private val PORTAL_HOSTS = setOf("mitm.it", "kokako.ca")
        private val PORTAL_PATHS = setOf("/", "/ca.crt", "/ca.der", "/cert/pem", "/cert/der")

        /**
         * Decides whether a request should be answered by the built-in CA portal.
         *
         * Requests whose Host is a portal host (`mitm.it`, `kokako.ca`) always match.
         *
         * The path-only fallback (`/`, `/ca.crt`, ...) is meant for clients that hit the proxy port
         * directly (e.g. `http://<proxy-ip>:4272/`). It must only be enabled for plain-HTTP requests
         * received on the proxy frontend: inside a MITM'd HTTPS tunnel every request is sent in
         * origin-form (`GET / HTTP/1.1`), so enabling it there would hijack the root page (and any
         * `/ca.crt`-like path) of every intercepted HTTPS site.
         */
        internal fun isPortalRequest(
            hostHeader: String,
            uri: String,
            allowPathFallback: Boolean,
        ): Boolean {
            val cleanHost = hostHeader.substringBefore(':').lowercase()
            if (cleanHost in PORTAL_HOSTS) return true
            if (!allowPathFallback) return false
            if (uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true)) return false
            return uri.substringBefore('?') in PORTAL_PATHS
        }

        internal fun parseAuthority(
            authority: String,
            defaultPort: Int,
        ): Pair<String, Int> {
            val lastColon = authority.lastIndexOf(':')
            if (lastColon > 0 && !authority.endsWith("]")) {
                val host = authority.substring(0, lastColon).removePrefix("[").removeSuffix("]")
                val port = authority.substring(lastColon + 1).toIntOrNull() ?: defaultPort
                return host to port
            }
            return authority.removePrefix("[").removeSuffix("]") to defaultPort
        }
    }

    private fun serveCertPortal(
        ctx: ChannelHandlerContext,
        uri: String,
    ) {
        val path =
            uri
                .substringAfter("://", uri)
                .let {
                    if (uri.contains("://")) "/" + it.substringAfter("/", "") else uri
                }.substringBefore('?')

        when (path) {
            "/ca.crt", "/cert/pem" -> {
                val bytes = ca.exportPemBytes()
                val resp = DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK, Unpooled.wrappedBuffer(bytes))
                resp.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/x-x509-ca-cert")
                resp.headers().set("Content-Disposition", "attachment; filename=\"Kokako-CA.crt\"")
                resp.headers().set(HttpHeaderNames.CONTENT_LENGTH, bytes.size)
                ctx.writeAndFlush(resp).addListener(ChannelFutureListener.CLOSE)
            }

            "/ca.der", "/cert/der" -> {
                val bytes = ca.exportDerBytes()
                val resp = DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK, Unpooled.wrappedBuffer(bytes))
                resp.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/pkix-cert")
                resp.headers().set("Content-Disposition", "attachment; filename=\"Kokako-CA.der\"")
                resp.headers().set(HttpHeaderNames.CONTENT_LENGTH, bytes.size)
                ctx.writeAndFlush(resp).addListener(ChannelFutureListener.CLOSE)
            }

            else -> {
                val html = buildPortalHtml(ca.sha256Fingerprint(), _boundPort.value)
                val bytes = html.toByteArray(Charsets.UTF_8)
                val resp = DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK, Unpooled.wrappedBuffer(bytes))
                resp.headers().set(HttpHeaderNames.CONTENT_TYPE, "text/html; charset=utf-8")
                resp.headers().set(HttpHeaderNames.CONTENT_LENGTH, bytes.size)
                ctx.writeAndFlush(resp).addListener(ChannelFutureListener.CLOSE)
            }
        }
    }

    private fun resolveHttpUrl(
        rawUri: String,
        scheme: String,
        hostHeader: String,
    ): String {
        if (rawUri.startsWith("http://", ignoreCase = true) || rawUri.startsWith("https://", ignoreCase = true)) {
            return rawUri
        }
        val cleanPath = if (rawUri.startsWith("/")) rawUri else "/$rawUri"
        val safeHost = hostHeader.ifBlank { "localhost" }
        return "$scheme://$safeHost$cleanPath"
    }

    private fun buildPortalHtml(
        fingerprint: String,
        port: Int,
    ): String =
        """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1" />
          <title>Kokako Root CA Portal</title>
          <style>
            body{font-family:-apple-system,BlinkMacSystemFont,Segoe UI,Roboto,sans-serif;background:#0e1117;color:#e6edf3;margin:0;padding:32px;}
            .card{max-width:680px;margin:0 auto;background:#161b26;border:1px solid #252e42;border-radius:16px;padding:28px;}
            h1{margin:0 0 8px;font-size:24px;color:#fff;}
            p{color:#94a3b8;line-height:1.5;}
            .btns{display:flex;gap:12px;flex-wrap:wrap;margin:20px 0;}
            a.btn{display:inline-block;padding:12px 18px;border-radius:10px;text-decoration:none;font-weight:600;background:#6366f1;color:#fff;}
            a.btn.sec{background:#1e2534;border:1px solid #334155;color:#e2e8f0;}
            code{background:#0b0f17;padding:4px 8px;border-radius:6px;font-size:12px;word-break:break-all;color:#38bdf8;}
          </style>
        </head>
        <body>
          <div class="card">
            <h1>Kokako Proxy Root CA</h1>
            <p>Install &amp; trust this Root CA on your mobile device or desktop OS to inspect HTTPS traffic on proxy port <strong>$port</strong>.</p>
            <div class="btns">
              <a class="btn" href="/ca.crt">Download PEM Certificate (.crt)</a>
              <a class="btn sec" href="/ca.der">Download DER Certificate (.der)</a>
            </div>
            <p><strong>SHA-256 Fingerprint:</strong><br/><code>$fingerprint</code></p>
            <p><strong>iOS:</strong> Install profile -&gt; Settings -&gt; General -&gt; About -&gt; Certificate Trust Settings -&gt; Enable full trust.</p>
            <p><strong>Android:</strong> Download <code>.crt</code> -&gt; Settings -&gt; Security -&gt; Encryption &amp; Credentials -&gt; Install CA Certificate.</p>
          </div>
        </body>
        </html>
        """.trimIndent()

    private class RelayHandler(
        private val outboundChannel: Channel,
    ) : ChannelInboundHandlerAdapter() {
        override fun channelRead(
            ctx: ChannelHandlerContext,
            msg: Any,
        ) {
            if (outboundChannel.isActive) {
                outboundChannel.writeAndFlush(msg)
            } else {
                if (msg is ByteBuf) msg.release()
                ctx.close()
            }
        }

        override fun channelInactive(ctx: ChannelHandlerContext) {
            if (outboundChannel.isActive) {
                outboundChannel.writeAndFlush(Unpooled.EMPTY_BUFFER).addListener(ChannelFutureListener.CLOSE)
            }
        }

        override fun exceptionCaught(
            ctx: ChannelHandlerContext,
            cause: Throwable,
        ) {
            outboundChannel.close()
            ctx.close()
        }
    }
}
