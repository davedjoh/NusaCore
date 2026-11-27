# Vanilla+ menu implementation

## Approved design

The user chose the Vanilla+ direction and approved the rendered FigCraft concept on 2026-11-06. Antislop applies during implementation. The editable design is `D:\mods\design\nusacore-menu.figcraft`; the brief, font license and exported previews are beside it.

> **Superseded on 2026-11-25.** The navigation and the scroll model changed. The menu now has a six-page left rail
> (Tanah, Akses, Klaim, Guild, Quest, Pajak), nothing is marked `soon`, and a page does not scroll: lists paginate and
> every result lands in a fixed strip under the content. The palette, the portrait bay and the Vanilla+ rules below
> still stand. The current contract is [`guild-quest-panels.md`](guild-quest-panels.md); the sections below describe
> the 2026-11-06 build and the tests that were run against it.

One stone-grey work surface presents the current land status, then the next available action. The player portrait has its own dark bay. Horizontal Tanah/Akses navigation replaces the old vertical rail. Guild and Quest remain marked `soon`. The production screen uses Minecraft's actual font and player model, not the design placeholders.

Palette: panel `#D0D1C9`, raised edge `#F1F2EA`, inset `#BABDB2`, primary ink `#242820`, secondary ink `#4B5245`, portrait bay `#343B30`, moss action `#4F6534`, action text `#F5F7EB`, control border `#5B6353`, destructive ink `#793C32`.

The large land heading establishes hierarchy. The moss accent marks the primary action, not every data field. Rectangular scope badges carry the actual `build`, `containers` and `use` permissions. Expiry stays `belum diatur` until a lifecycle policy exists.

## Action contract

The menu uses the same claim services as the commands. Requests carry a menu id, snapshot revision, request id and the displayed chunk. The server compares these to the current subscription and player location and checks the permission node and ownership again. Normal players cannot manage administrator claims simply because the displayed land status is ADMIN.

Trust entries carry UUIDs separately from display labels so an offline, shortened UUID label is never used as an identity. A mutation stays pending until the durable service operation finishes. Client views do not change optimistically. Releasing a claim requires confirmation. Claim, release, trust, untrust and administrator removal show their equivalent command hints.

The snapshot's breaking wire layout uses a new channel rather than assuming an in-payload version can protect a decoder from an incompatible layout. Client and server must receive the same release through the modpack.

## Evidence locations

- Baseline: the copied 1.21.11 checkout passed `gradlew build` before this redesign.
- Unit and codec checks: `build/test-results/test` and `build/reports/tests/test`.
- Temporary client verification: external source and Gradle init script under `C:\Users\Dave\AppData\Local\Temp\opencode\nusacore-visual-test*`. It is not included in the release jar and never changes the production entrypoints or permission provider.
- FigCraft geometry and palette checks: `D:\mods\design\README.md`.
- In-game screenshots: `verifier-evidence/menu-v0.2.0/`.

### Client verification, 2026-11-06

A Fabric client gametest (`runClientGameTest` with the temporary init script) opened `/menu` in a test-only integrated server on 1.21.11. The final interaction run passed:

- Tab navigation and actual Enter/Space activation through Minecraft's keyboard handler; typed the trusted player's name and changed individual scope toggles.
- Claim, grant all three scopes, revoke build while preserving containers/use, revoke all remaining access, and complete unclaim. Outcomes were read back from the claim store.
- Cancel release by Escape and by its button; reopen and accept the confirmation.
- Resize to 480x270 and 320x240 GUI units, with focused controls fully revealed inside the scrolling content viewport.
- Mouse-wheel and Page Up/Page Down scrolling, plus a full UUID owner label wrapping inside the compact layout.
- HUD default-off, O on/off/on, and live own-land to wilderness updates while stationary.
- Disconnect while the menu is open; assert menu/HUD cleanup; connect to another test world and reopen `/menu` with the HUD still off.
- Mouse clicks through claim, tabs, release cancel/confirm and close; next/previous pagination across five trusted-player fixtures, including the final single entry.
- Other-player and administrator land with no mutation controls for an ordinary player; administrator removal only after the test permission provider grants the admin node.
- Loading and unavailable screen fixtures. These directly exercise rendering; storage failure and permission rejection are also covered in the handler tests.

Shift+Tab uses an explicit `KeyEvent` modifier mask at the screen boundary: Fabric client-gametest 4.3.5 constructs events with modifier `0` even while `holdShift()` is active. This is not an end-to-end hardware modifier test. The harness observes private HUD state by reflection and also captures the visible on/off frames.

`build` and the final client run completed with exit 0 in 1m 6s. JUnit: **356 tests, 0 failures, 0 errors, 0 skipped**. Final build/interaction log: `C:\Users\Dave\AppData\Local\Temp\opencode\nusacore-final-acceptance.log`. The earlier `clean build` also passed. These checks use the existing dependencies; the verifier sources and permission stub are outside the release source sets. The release jar metadata is version `0.2.0`, Minecraft `1.21.11`, and contains no verifier classes.

Reproduction on this machine (temporary verifier sources must still be present):

```powershell
$env:JAVA_HOME='C:\Users\Dave\AppData\Roaming\.minecraft\runtime\java-runtime-epsilon\windows-x64\java-runtime-epsilon'
.\gradlew.bat build runClientGameTest --no-daemon '-Dorg.gradle.java.installations.paths=C:\Users\Dave\.gradle\jdks\jdk-21.0.12.1+1' --init-script C:\Users\Dave\AppData\Local\Temp\opencode\nusacore-visual-test.init.gradle --console=plain
```

The first run surfaced four defects, fixed before the screenshots in `verifier-evidence/menu-v0.2.0/` were taken:

- Server results appeared in English inside the Indonesian menu. The menu now has its own text for every result key (`ClaimMenuText.result`, covered by `ClaimMenuTextTest`); chat commands keep their English text.
- An offline trusted player showed as a raw UUID. Names now also come from the server's in-memory profile cache (`get(UUID)` reads a map and never performs a lookup), falling back to the UUID only when the server has never seen the player.
- The previous result stayed on screen after moving to a form or another page, so it read as a new message. Opening a form, cancelling, or switching page now clears it.
- The action row was pinned to the bottom of the content area, which pushed it below the fold at 320x240 and left a gap on wide screens. It now follows the details. Wilderness no longer shows "Dibuat" and "Kedaluwarsa" rows that have no value, and vanilla dimensions drop the `minecraft:` prefix.

The final review restored command hints, moved remaining user-facing screen labels into `core/message`, and corrected wilderness narration to omit creation/expiry fields. The extended run exposed disconnect cleanup calling `setScreen` on Netty. Menu and HUD cleanup now run on the client thread, use atomic connection epochs to reject late work, reset on join, and avoid sending close/action packets on a closed connection. The same menu-open disconnect scenario passed after the fix, with no off-thread screen error.

An externally changed land snapshot also clears an earlier action's feedback, so an old successful release cannot describe another player's newly claimed land. The correlated result's own refresh preserves its acknowledgement.

The passing client log still contains vanilla/test-environment diagnostics for anisotropic filtering `0`, an empty audio-device option, and an absent empty `build/resources/client` directory. They did not prevent assertions, rendering or exit 0. This is not a claim of a warning-free game log.

Not covered here: real LuckPerms with two accounts on a dedicated server, AutoModpack delivery, protocol mismatch against another installed version, physical GUI-scale settings Small/Large/Auto, or walking/teleporting across chunk and dimension boundaries. Permission and stale-location behavior have automated handler/state tests, but the client harness grants nodes through a stub.

Independent refie review has not completed because the configured subagent models were unavailable. The broader PRD is not complete: the `MenuShell`/section split, shared view publisher, full language-file migration and later modules remain separate phases. No PRD checkbox is marked complete by these local menu checks.

`git diff --check` still flags existing final blank lines in `build.gradle`, `BootstrapMetadataTest.java` and `LevelSpawnSurfaceTest.java`. All three match the carried original checkout byte-for-byte; this redesign preserves them.

### Design evidence, 2026-11-06

The main frame rendered after reopening the saved native file is byte-identical to the original MCP export (SHA256 `6243A68E6AC33E8722712AF10F4854935FD379D55F245EFE7E37B640CE78BF3A`). The preview font is supplied with its OFL license; loading it reports no missing fonts. All visible child bounds stay inside their FigCraft parents.

Text contrast on the intended surfaces is 9.75:1 for primary ink, 5.26:1 for secondary ink, 5.98:1 on the primary action and 7.83:1 for secondary portrait text. Control borders were adjusted to 3.28:1; scope labels on the inset use primary ink. This evidence applies to the design palette and does not replace live game checks.

The implemented `MenuPalette` was checked separately: primary text/panel 9.75:1, secondary text/panel 5.26:1, primary action label 5.98:1, destructive text/panel 5.45:1, scope text/inset 7.87:1, portrait label/bay 10.69:1, and control border/panel 4.07:1. The screenshot set includes native player models, real test-server snapshots, and explicitly named loading/unavailable render fixtures.

The local antislop gate and its per-rule evidence are recorded in [menu-antislop-gate.md](menu-antislop-gate.md). It does not claim independent review or live-server acceptance.

## Release

This implementation targets local version **0.2.0**, Minecraft **1.21.11**, Java **21** and Fabric API **0.141.6+1.21.11**. The existing published release remains untouched. Suggested next tag after acceptance: `v0.2.0`.

Verified local artifact: `build/libs/nusacore-0.2.0.jar`, SHA256 `790ED3D46D3F20E787591A0FF950401029E8B56D84D0D452D2C09DEE30E81405`. No commit, push or tag was made.
