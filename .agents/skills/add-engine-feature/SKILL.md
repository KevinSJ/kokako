---
name: add-engine-feature
description: Workflow for adding or changing a Kokako proxy/mock/extension/plugin feature end-to-end — domain model, runtime, REST/RPC API, Compose UI, and tests. Use when implementing new capabilities in shared/ or composeApp/.
---

# Adding an engine feature

1. **Model & pure logic** → `shared/src/commonMain/kotlin/dev/kokako/{model,filter,template,har}`. Keep it platform-free; add tests in `shared/src/commonTest`.
2. **Runtime wiring** → `shared/src/desktopMain/kotlin/dev/kokako/`:
   - Request/response processing: `proxy/FlowPipeline.kt` (order: temp mocks → data manager → extensions → upstream → throttling).
   - Lifecycle/singletons: `engine/KokakoRuntime.kt`.
   - Persistence/config: `config/ConfigManager.kt`, `dm/DataManager.kt`, `store/`.
   - Extensions JS API: `extension/ExtensionEngine.kt` (`installApi`); add an example to `BuiltinExamples.kt` if user-facing.
   - Plugins: implement `plugin/KokakoPlugin.kt`, register in `PluginManager`.
3. **API surface** → REST routes in `api/KokakoApiServer.kt`; Chrome-extension RPC in `rpc/KokakoRpcHandler.kt`. Keep both consistent.
4. **UI** → state in `composeApp/.../ui/state/KokakoUiState.kt`, actions in `composeApp/src/desktopMain/.../KokakoController.kt`, screens under `ui/screens`. Add shortcuts in `model/ShortcutModels.kt`.
5. **Tests**: integration tests in `shared/src/desktopTest` (see `EngineIntegrationTest.kt` for starting runtime on ephemeral ports with temp dirs); UI tests in `composeApp/src/desktopTest`.
6. **Docs**: update README capability list if user-visible.
7. Run the `build-and-test` skill; if touching proxy/CA/API/extension, also run `security-review`.
