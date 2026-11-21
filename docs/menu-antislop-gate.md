# Vanilla+ menu local design gate

Scope: the approved FigCraft port and its local Minecraft client verification, 2026-11-06. This is a self-review of the menu, not independent refie approval or dedicated-server acceptance. See [menu-redesign.md](menu-redesign.md) for the runtime limits and evidence paths.

## Hard gates

- R-02 PASS: menu strings in `ClaimMenuText`, client UI source and lang JSON contain no em dashes.
- R-03 PASS for the desktop game's tested GUI sizes: layout assertions and screenshots cover 640x360, 480x270 and 320x240 GUI units; Tab reveals scrolled-out controls. Native buttons are 22 GUI units tall (44 physical pixels at the tested scale 2). Touch/mobile is not a shipped target.
- R-17 PASS: coordinates, claim count, owner, creation time and trust scopes come from committed server snapshots; expiry is explicitly unset.
- R-18 PASS: no testimonials or fabricated social proof exist.
- R-23 PASS: the approved composition uses the actual Minecraft player model; FigCraft's model placeholder is documented as a preview fixture.
- R-24 PASS: Tanah and Akses open implemented pages; Guild and Quest are non-interactive labels marked `soon`.
- R-25 PASS: implemented normal text pairings exceed 4.5:1; the weakest checked pairing is secondary text on the panel at 5.26:1. Control borders exceed 3:1.
- R-26 PASS: the client verifier activates claim, release/cancel, trust, scope toggles, scoped/all untrust, tabs, pagination, administrator removal and close. No unfinished module is a button.
- R-27 PASS: empty access, waiting/unavailable fixtures and pending/result paths exist; client frames cover empty/waiting/unavailable, and handler/state tests cover storage failure and timeout without optimistic mutation.
- R-28 PASS: no FAQ exists.
- R-32 PASS at the tested input boundaries: Tab, Enter, Space and Escape use Minecraft input; Shift+Tab uses an explicit modifier event because this Fabric test helper omits modifier masks. Focus is visibly outlined and fully revealed.
- R-33 PASS: changes were made directly in Java/message source with the patch tool; no source-rewriting helper ships.
- R-34 PASS: the approved fixed stone palette is the only shipped menu theme; there is no partial theme toggle.
- R-35 PASS for local verification: build and client gametests passed, screenshots were inspected, and the console's remaining test-environment diagnostics are recorded. Dedicated-server acceptance is separately pending.
- R-36 PASS: no invented security, performance or customer claims appear in the UI.
- R-37 PASS: `D:\mods\design\DESIGN.md` and the approved native `.figcraft` document supply the direction.
- R-38 PASS: production fields are server data; test names are verifier fixtures, and Guild/Quest/expiry are visibly unfinished.

## Purpose gates

- R-01 PASS: stone neutrals provide the work surface; moss marks the primary available action. No gradients or colored glows.
- R-04 PASS: no decorative icon library or generic AI glyphs.
- R-06 PASS: native Minecraft typography matches the host game; the larger land heading establishes hierarchy.
- R-07 PASS: no background grid or decorative pattern.
- R-08 PASS: buttons use action labels, without decorative arrows.
- R-09 PASS: rectangular scope badges represent actual build/containers/use grants.
- R-10 PASS: no glassmorphism.
- R-12 PASS: no floating-card shadows; pixel edges distinguish controls from the panel.
- R-13 PASS: no glow; focus is a high-contrast inset outline.
- R-14 PASS: land facts and the trusted-player list determine the layout; no feature-card grid.
- R-19 PASS: one 140 ms panel entrance establishes the overlay; content has no stagger or loops.
- R-22 PASS: the portrait is the current player's model, directly relevant to ownership management.

## Liveliness

- Dials PASS: ENERGY 2 / RHYTHM 2 / MOTION 2 are stated in the approved brief and README.
- Consistency PASS: restrained moss actions, a dark portrait bay and one entrance transition match those dials.
- Focal point PASS: the land state or current form heading leads each screen.
- Whitespace PASS: separate gaps group identity, land facts, actions and feedback; actions follow the details.
- Accent PASS: moss is reserved for the next primary action.
- Identity PASS: squared stone edges, native pixel text and the live player model tie the menu to Minecraft.
- Design read PASS: the brief identifies an in-game land-management screen for survival players before implementation.

## Craftsmanship and quality locks

- C-1 PASS: the brief records reasons for palette, typography, layout, badges, portrait and motion.
- C-2 PASS: local input verification covers all control types; unfinished modules have no interactive affordance.
- C-3 PASS: the screen contains current land facts, access management and actions, without template filler.
- C-4 PASS within tested conditions: compact scrolling/focus, empty/waiting/error rendering, disconnect/reconnect and committed result ordering have evidence. Wider live-server coverage remains explicit.
- C-5 PASS: UI facts are server values; test results and limitations are recorded rather than inferred.
- R-05 PASS: content-driven land/access/form layouts replace the old rail; no landing-page template.
- R-11 PASS: square pixel edges are consistent throughout.
- R-15 PASS: labels name the operation: claim, release, grant access and revoke access.
- R-16 PASS: no AI marketing language.
- R-20 PASS: the portrait bay, native model and stone/moss controls retain the approved Vanilla+ identity.
- R-21 PASS: the fixed palette follows the explicit approved design; the dark bay separates the character from the land facts.
- R-29 PASS: stone neutrals, moss action color and subdued destructive ink form a defined palette.
- R-30 PASS: the implementation follows the user's approved FigCraft source, not an unrelated product clone.
- R-31 PASS: one-line rationales are preserved in `D:\mods\design\DESIGN.md` and `docs/menu-redesign.md`.
