# Lunar Soul: Nova's design system

Nova's UI uses its own component set in `app/src/main/java/com/myassistant/app/ui/lunar`, built on Compose
`foundation`. There is **no Material library** in the build (`material3`, Material icons and Lottie were removed in
PR #31). Screens import `com.myassistant.app.ui.lunar.*`. `ui/theme/Theme.kt` maps `AssistantTheme` to `LunarTheme`
and `AppBackdrop` to `SkyBackdrop`. The app is always dark.

## Looks (themes)

Nova ships ready-made looks that the user picks, not edits: Settings → المظهر (from the chat menu in Lunar Soul,
or the compass sheet in Harbor). The choice is saved (`ui` prefs, key `theme`) and switches the whole app at once.

| Look | What it is |
|---|---|
| **Lunar Soul** (default) | The silver night sky described below: stars, glass, moonstone, chat bubbles |
| **Harbor** | Deep teal water, celadon and lantern gold; a harbor panorama above the chat (`res/drawable-nodpi/nova_harbor.jpg`) that folds while you type or scroll; messages as journal entries; a compass sheet indexing every page |
| **Pocket Universe** (كون صغير, Android 13+) | A real-phase moon and a small craft orbiting it over a still star field, frosted glass panels (`ui/universe/`, its own prefs file `universe`). Below Android 13 it can't be picked, and a saved choice shows Lunar Soul |

How it is built:
- `ui/lunar/Themes.kt`: `NovaTheme` (the list of looks) and `Themes` (the current one, as Compose state).
- `Lunar.colors`, `Lunar.brush`, `Lunar.type` and `Lunar.shapes` read the current look's `Palette`, `Brushes`,
  `TypeSet` and `ShapeSet`, so screens keep reading tokens exactly as before.
- Components drawn differently (`SkyBackdrop`, `LunarCard`, `IconWell`, `LunarTopBar`, buttons, switch, check,
  chips, tabs, field, menu and sheet, `NovaOrb`, `SectionHeading`, `QuietWater`, `HorizonCount`) branch on
  `Themes.harbor`.
- The chat lays out differently per look: `ui/chat/lunar/`, `ui/chat/harbor/` and `ui/chat/universe/`; `ui/ChatScreen.kt`
  picks one. Small pieces are Lunar's: Harbor uses its error card, thinking line, slash suggestions, reply bar and
  voice halo; Pocket Universe its error card, slash suggestions, reply bar, mode badge and steps chip.
- `AppRoot` keys the whole tree on the look, so a switch redraws everything.
- Adding a look: a `NovaTheme` entry, its token sets in `Lunar.kt`, and branches only where its drawing differs.

The rest of this page describes Lunar Soul.

## Files

| File | Contents |
|---|---|
| `Lunar.kt` | Tokens: `Lunar.colors`, `Lunar.brush`, `Lunar.font`, `Lunar.type`, `Lunar.shapes`; `LocalContentColor`, `LocalTextStyle`; `LunarTheme` (no-ripple indication, selection colours) |
| `Basics.kt` | `Text` (String and AnnotatedString), `Icon`, `MoonlightIndication` (a soft press wash instead of a ripple) |
| `NovaIcons.kt` | 34 line icons drawn as vectors (1.6 stroke). Back, Reply and OpenOut mirror in RTL |
| `Surfaces.kt` | `LocalHaze`, `Modifier.glass`, `Modifier.floating`, `SkyBackdrop`, `LunarCard` + `CardTone`, `IconWell`, `LunarTopBar`, `LunarPage` (scaffold), `LunarDivider`, `drawCrescent` |
| `Controls.kt` | `LunarButton` + `ButtonKind` (Primary, Quiet, Soft, Ghost, Danger), `LunarIconButton`, `LunarSwitch`, `LunarCheck`, `LunarChip`, `LunarTabs`, `LunarSpinner`, `LunarProgressBar`, `pressScale`, `moon()` and `topEdge()` draw helpers |
| `Field.kt` | `LunarField` (same parameters as Material's OutlinedTextField plus `shape`) |
| `Overlays.kt` | `LunarDialog`, `LunarMenu` + `LunarMenuItem`, `LunarSheet` |
| `NovaOrb.kt` | `NovaOrb` and `OrbState`, Nova's animated identity |

## Tokens

- **Palette**: Obsidian Night `#090D16`, Midnight Navy `#111B2B`, Moonlit Silver `#C5CFDA`, Lunar Mist `#8999AD`,
  Dusty Blue `#647C98`, Muted Lavender `#77758D`, plus derived panels (`panel`, `panelHigh`, `panelTop`, `well`),
  text colours (`text #DCE3EB`, `textMuted`, `textFaint`), and calm status colours (`danger #D9A3A3`,
  `success #9DBFAE`). No neon, no saturated accents.
- **Brushes**: `sky`, `rim` (top-lit edge), `moonstone` (primary buttons, chosen chips), `pane` (quiet
  buttons, resting chips), `rose` (danger), `cardRim` (card edge lit from the top corner).
- **Type**: IBM Plex Sans Arabic (OFL, `res/font/plex_arabic_*.ttf`, licence in `tools/IBM_PLEX_LICENSE.txt`), five
  weights. Styles `display` 30, `title` 20, `heading` 17, `headingSmall` 15, `body` 16/27, `bodyMid` 15,
  `bodySmall` 14, `label` 13, `micro` 11. Every style sets `TextDirection.Content`, so English paragraphs lay out
  LTR inside the RTL app.
- **Shapes**: chip 10, small 14, card 18, panel 22, composer 26, sheet top 30, pill.

## Surfaces and light

- **Sky** (`SkyBackdrop`): drawn once and never animated, because glass blurs it and an animated sky would force
  the blur to recompute every frame. Layers: gradient, moonlight bloom from the top corner (start side), a soft
  lavender haze laid diagonally, 170 stars of uneven size and brightness (fixed seed, so the field is stable), mist
  from the bottom.
- **Glass** (`Modifier.glass`): real blur with Haze where the screen provides a `LocalHaze` source (the chat
  screen), a tinted veil elsewhere (dialogs and sheets live in their own windows, which have no blur source). On top:
  an angled sheen, a slightly deeper bottom, a bright hairline along the top edge and a top-lit rim. Use it only on
  floating surfaces (top bar, composer, voice panel, menus) to keep the blur cost low.
- **Cards** (`LunarCard`): matte navy with a faint vertical light gradient and the `cardRim` edge.
- **Controls**: moonstone primary buttons with a top highlight and a soft shadow; glass quiet buttons; muted rose
  danger buttons; the eclipse switch (a moon in a recessed slot: shadowed at the start when off, lit with a glow at
  the end when on; it follows reading direction); the moon checkbox (empty ring → lit moon with a navy tick);
  moonstone chips when chosen; recessed fields with a moonlight line along the bottom on focus.

## Nova Orb and animation

`NovaOrb(state, size, level, beat, ring, animated, dim)` draws a lit sphere (radial shading, craters, limb
darkening, a soft terminator shadow that drifts through phases), a ring tilted −20° whose back half is drawn behind
the sphere and front half over it, and a small companion moon on the ring.

| State | Motion | Driven by |
|---|---|---|
| `Idle` | Floats gently (6 s sine), slow glow breathing | Time |
| `Listening` | Light and glow swell, terminator recedes | `level()`: `Listener.state.level` (mic RMS, 0..1), smoothed per frame |
| `Thinking` | Ring brightens, companion orbits faster | `vm.busy` |
| `Speaking` | A short pulse of light and scale per spoken word | `beat`: `Speaker.beat`, incremented in TTS `onRangeStart` (engines that don't report word ranges just show the speaking glow) |

Where it appears: chat top bar (state from listening/speaking/busy; dimmed when no API key), the voice panel above
the composer, the empty chat (large, Idle or Thinking), and the thinking line. Answers use a still mini-moon drawn
by `Modifier.novaVoice()` so long chats don't run many animations.

Performance rules the orb follows:
- All moving values are float states read only inside draw or `graphicsLayer` lambdas, so frames redraw the orb's
  layer and never recompose.
- The frame loop uses `withInfiniteAnimationFrameNanos`, which respects `InfiniteAnimationPolicy` (Compose tests
  can reach idle).
- It holds still when the system animator duration scale is 0 (Developer options or accessibility "remove
  animations"), and with `animated = false`.

Other motion: `pressScale` springs on press; the composer's send orb crossfades between Voice, Send and Stop and
flashes the rim on send; dialogs spring in; menus unfold; the sheet drags to dismiss; `LunarSpinner` orbits a dot.

## Composer

`ui/chat/lunar/ChatInput.kt` `InputBar`: the glass capsule is a separate layer behind the row, so the 56 dp send orb (measured
as 44 dp) rises past the capsule edge. A faint pool of moonlight is drawn under it. The + bead opens the menu (attach
file, strict mode, chat modes); Spark opens quick actions; the mic starts voice. Layout and behaviour are unchanged
from before the redesign.

## Adding UI

- Use Lunar components; if one is missing, add it to `ui/lunar` rather than pulling in Material.
- Read colours and type from `Lunar.*` tokens, not literals, except inside the design system itself.
- Keep glass for floating surfaces only, and never animate anything a glass surface blurs.
- Test both directions: the app forces RTL; English content must still read LTR.
