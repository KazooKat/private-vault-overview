# API corrections and confirmations

## Names marked VERIFY in Tasks 5-8

**None needed correcting.** Every `VERIFY`-marked 26.2 name in the plan compiled as written, and the
runtime smoke test in Task 9 exercised them for real without a single `NoSuchMethod`/`NoSuchField`
failure. There is nothing to record here, which is the good outcome.

## fabric-client-gametest-api-v1, confirmed for 26.2

Established by `javap` against
`fabric-client-gametest-api-v1-6.0.0+515ac5339e.jar`, which is the version
`fabric-api:0.156.0+26.2` depends on (read from its POM). These are read off the compiled artifact,
not inferred from docs.

- Entrypoint key is `fabric-client-gametest`; the interface is
  `net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest`, single method
  `runTest(ClientGameTestContext)`.
- The published jar is in **Mojang-named** mappings (`net.minecraft.client.KeyMapping`), so signatures
  read directly against the project's own namespace.
- `ClientGameTestContext` gives `waitTicks`, `waitFor(Predicate<Minecraft>)`,
  `waitForScreen(Class)` (matched with `Class.isInstance`, so subclasses match),
  `clickScreenButton(String)`, `takeScreenshot`, `getInput()`, `worldBuilder()`,
  `runOnClient`/`computeOnClient`.
- `clickScreenButton(String)` resolves its argument through `Component.translatable(key).getString()`
  and compares against `Button.getMessage().getString()`. An untranslated key falls back to itself,
  so it matches buttons labelled with `Component.literal("Done")` as well as translated ones.
- `TestInput.setCursorPos` feeds `MouseHandler.onMove` directly, which takes **raw window pixels**.
  GUI-space coordinates must be scaled by `screenWidth / guiScaledWidth` first.
- `TestServerContext.runCommand` runs on the integrated server and does **not** fire
  `ClientSendMessageEvents.COMMAND`. To exercise a client-side send, call
  `client.getConnection().sendCommand(...)` from `runOnClient`, or click the UI that does.

### Limitation: synthetic key events carry no modifiers

`TestInputImpl` constructs every synthetic key event as `new KeyEvent(key, 0, 0)` — the modifier bits
are hardcoded to zero. `holdControl()` does press left-control, and `InputConstantsMixin` makes
`InputConstants.isKeyDown` agree, but an `EditBox` in 26.2 reads the modifier off the event, so
**Ctrl+A select-all does not work** under the gametest API.

Clear a text field with `END` followed by N backspaces instead. This is a constraint of the test
harness, not of the mod.

### Build wiring

`enableGameTests` is the only `GameTestSettings` switch that attaches a game-launching run to
`check` (confirmed in `FabricApiTesting.configureTests` bytecode: the `check` wiring sits inside the
`enableGameTests` branch, and the `clientGameTest` run config created afterwards is never added to
it). Leaving it `false` and `enableClientGameTests = true` gives a `runClientGameTest` task that
`gradlew build` will not trigger.
