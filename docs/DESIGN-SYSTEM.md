# Pocket Universe

Nova has one dark, RTL interface for Android 13 and later (API 33+). It uses Compose Foundation
and Nova’s own Lunar components in `app/src/main/java/com/myassistant/app/ui/lunar`. Use the existing
tokens and components across screens. Add missing controls there. The app has no Material dependency.

## Startup and settings

- `AssistantApp` loads `UniverseSettings` from the existing `universe` preferences. Old `ui/theme` values
  such as `lunar` and `harbor` are ignored. Opening the app always shows Pocket Universe.
- The compass opens **دليل نوفا**. Choose **إعدادات كوني** to open the existing `theme` settings route.
  It shows the phase, body selector, preview and controls for the sky, glass, moon, Voyager, motion and power.
- `AppRoot` hosts one persistent `UniverseSky` and a touch layer. Chat navigation keeps its saveable
  state. The prayer and strict-mode activities use the same palette and a still `SkyBackdrop`.

## Tokens and components

| Role | Choice |
| --- | --- |
| Background and surfaces | Charcoal #101216, graphite #1C1F25, raised #292D33, recessed #15171B |
| Text and accents | Pearl #E4E2DE, slate #B0B4BD, silver #B9BEC6, violet #B4B1BE |
| Feedback | Sage #A9C4B4, rose #E3A6A2, plus explicit text or icons |
| Type | IBM Plex Sans Arabic, display 28 sp, title 21, heading 18, body 16/28, label 13, micro 12 |
| Corners | Chip 12 dp, small 14, card 20, composer 22, panel 24, sheet top 28 |

Use `Lunar.colors`, `Lunar.brush`, `Lunar.type` and `Lunar.shapes`. Body paragraphs follow their first
strong character with `TextDirection.Content`. Labels are short Egyptian Arabic. Preserve literal user
content and force slash commands LTR. Directional icons mirror in RTL.

- `LunarPage` measures the bars first. Apply its padding once. `LunarTopBar` has a reserved moon slot.
- `LunarCard` fills the available width, with matte or frosted glass and a fine top edge. Use a bounded
  width on tablets. Keep titles and long values free to wrap. Use `SectionHeading` for accessible headings,
  `QuietWater` for empty lists and `HorizonCount` for summary counts.
- `LunarButton` uses polished moonstone for primary actions. Use quiet, soft, ghost and danger variants
  for secondary or destructive actions. Keep separate confirmation and refusal controls.
- Use `LunarIconButton`, `LunarCheck`, `LunarSwitch`, `LunarField`, `LunarTabs`, `LunarChip`,
  `LunarMenu`, `LunarSheet` and `LunarDialog`. Give icon actions a spoken label and aim for 48 dp targets.

## One chat

`ui/chat/universe/` contains the conversation, composer, message actions, shared extras and compass.
The compass sheet groups daily tools, assistant settings, privacy and appearance, including memory and
reminders. Tapping the model opens the picker or provider setup. The top bar never folds: the compass and
the NOVA wordmark are its only parts, and its end corner stays empty. The moon floats in the largest free
gap between messages, and falls back to that corner when the conversation fills the screen, so it is always
in view while scrolling and typing. Don't add a control to that corner or a panel that hides the moon.
A down arrow returns to the newest message.

Keep the single permanent chat and older-message paging. Preserve streamed replies, file and video
cards, quote, edit, copy, share, regenerate, tool steps, error, permission and confirmation cards.
The plus menu offers attachments, strict mode and chat modes. The composer keeps shortcuts, voice,
send and stop accessible. Measure the editor before the scrollable notices and suggestions.

## Rendering and motion

The Haze source contains only the static charcoal backdrop and batched, seeded stars. Keep moving
content out of it. The foreground moon, halo and spacecraft redraw independently. Read frame values
in draw or graphics-layer lambdas. Keep motion out of composition.

`MoonPhase` derives sunlight from the date without location. The terminator stays in view space while
the surface rotates. The sphere shader shades crater walls, highlands and darker plains. If the sphere
shader cannot compile, `CanvasMoon` projects the same sun vector onto a disc with an elliptical terminator.
The microphone level and speech beats drive light and ripples around the body. They leave the phase intact.

`MoonPlacement` checks the safe area and bounds registered with `Modifier.occupies`. A drag rotates
the surface, a held drag moves the moon, a pinch changes its scale and a tap cues the Voyager.
Depth and gyroscope settings move the foreground while the sky stays fixed.

The frame clock runs only while started. Motion set to zero, disabled Android animations and battery
saver stop the loop. The phase can still refresh once a minute. Reduced motion limits updates.
Battery saver also uses tinted glass without blur.

## Review before release

Check saved preferences, a new installation, long Arabic and mixed-language messages, 150% font size,
keyboard and landscape layouts, TalkBack, confirmations, paging, all composer modes and voice feedback.
Check shader failure, battery saver, disabled animation, app resume and frame time on a physical device.
