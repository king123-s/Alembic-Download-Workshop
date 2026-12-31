# Workshop UI Design System

## Purpose and authority

This document records the confirmed visual language for the Android app. The user-provided **Workshop Settings** screenshot is the dark-mode visual benchmark. Its implementation is documented in `app/src/main/res/layout/fragment_settings.xml`, `app/src/main/res/drawable/bg_settings_page.xml`, `app/src/main/res/drawable/bg_settings_panel.xml`, the brass control views under `ui/settings`, and `values[-night]/themes.xml`.

The product mode requirement is explicit:

| App mode | Visual source of truth | Surface treatment |
| --- | --- | --- |
| Dark | Confirmed Settings screenshot and its current implementation | Dark oak page, forged dark panels, brass controls and parchment text |
| Light | Existing Download page light palette and layout assets | Warm parchment page and parchment file cards, brass trim, dark ink text |

These are two presentations of the same workshop identity. Do not combine the dark Settings palette with the light Download palette inside one screen. The fixed dark bottom navigation is a shared shell element and remains dark in both modes, as shown in the Download host layout.

**Current implementation note:** `fragment_settings.xml` uses `bg_settings_page` and `bg_settings_panel`, neither of which has a `drawable-night`/light counterpart. Most Settings labels also use fixed pale text colors. Therefore the Settings page currently keeps its dark appearance when the light theme is selected. This document records the requested light-mode target; it does not imply that the source already implements it.

## Evidence rules

- Use screenshots to establish visual relationships: oak texture, brass hardware, grouping, and emphasis.
- Use XML, drawable layers, styles, and Canvas code for exact values.
- Screenshot pixel measurements are not treated as dp. Device density and image scaling are unknown.
- A visible shadow in a screenshot is not assigned an elevation unless a style or view property supplies one.
- Values marked **Confirm** are intentionally unresolved; do not fill them with guessed tokens.

## Visual character

The app reads as a medieval alchemy workshop through material layering rather than decorative illustration alone: dark oak or warm parchment, forged brass edges, engraved details, rivets, and restrained liquid-color accents. The Settings screenshot shows the strongest mechanical treatment: framed wood panels, clipped corner armor, round fasteners, rail-like sliders, gem-like switch knobs, and a fine ornament before each section rule.

The Download page uses the same brass, parchment, and oak vocabulary with a more document-like layout. Its task cards are parchment records with a double brass inset and file-type color accents. Keep that content structure where useful; the Settings page's card arrangement is not a required layout template.

## Color tokens

### Shared material tokens

Values below come from `app/src/main/res/values/colors.xml` unless the source file is named in the note.

| Role | Token | Value | Use |
| --- | --- | --- | --- |
| Brass | `alchemy_brass` | `#B68B4C` | Base metal, icon rims, outlines |
| Brass highlight | `alchemy_brass_light` | `#E4C27D` | Lit metal, filled brass controls |
| Brass text | `alchemy_brass_pale` | `#E2BE79` | Section labels and highlighted values on dark surfaces |
| Deep brass | `alchemy_brass_dark` | `#694B20` | Ink-like brass on parchment |
| Brass rim | `alchemy_rim` | `#96703A` | Secondary hardware |
| Parchment | `alchemy_parchment` | `#F1E4CA` | Light card base |
| Parchment light | `alchemy_parchment_light` | `#F5E9D0` | Raised light surfaces |
| Parchment dark | `alchemy_parchment_dark` | `#DFCAA2` | Light page base token |
| Parchment cream | `alchemy_parchment_cream` | `#FFF8EA` | Bright paper and dialog surface |
| Ink | `alchemy_ink` | `#2B1E16` | Primary text on parchment |
| Muted ink | `alchemy_ink_muted` | `#6E5A49` | Secondary text on parchment |
| Page text | `alchemy_text` | `#F5E9D3` | Main text on dark surfaces |
| Title text | `alchemy_text_title` | `#F3E1BD` | Headings and high-priority values on dark surfaces |
| Muted page text | `alchemy_text_muted` | `#B99E7C` | Supporting text on dark surfaces |
| Potion teal | `alchemy_potion` | `#2EC4B6` | Active download and positive flow accent |
| Error seal | `alchemy_seal` | `#B23A32` | Error accent on parchment |
| Bright error | `alchemy_seal_bright` | `#E06C62` | Error accent on dark surfaces |

Status colors have paired variants in `colors.xml`: `status_*` is the dark-ink set for parchment surfaces; `status_*_bright` is the brighter set for dark surfaces. Preserve the pairing instead of applying one status color to both modes. File-type accents are `file_type_video #2E6E9E`, `file_type_audio #7B5EA7`, `file_type_image #C9A227`, `file_type_archive #C98A3B`, `file_type_document #4E9A80`, and `file_type_generic #2EC4B6`.

### Dark mode: Settings benchmark

The Settings background is a layered drawable, not one flat token (`bg_settings_page.xml`):

- Vertical base gradient: `#2A2119` → `#1D1510` → `#110C09`.
- Repeating oak bitmap at alpha `0.38`.
- Warm radial light from `#32D7A65B` fading to transparent, radius `460dp`.
- Bottom vignette fades into `#77110C09` over `180dp`.

The Settings panel is a separate fixed dark component (`bg_settings_panel.xml`):

- Gradient: `#34271B` → `#281D15` → `#1B130F`.
- Outer brass stroke `#9A7545`, `1.5dp`, `4dp` corners.
- Oak texture alpha `0.16`.
- Inset clear stroke `#5AE2BD75`, `0.7dp`, `2dp` corners.
- Four `28dp` corner ornaments and four `8dp` rivets.

`bg_settings_panel` defines no Android elevation. Its apparent depth is produced by the layered gradients, grain, inset stroke, armor and rivets. The screenshot's exact drop-shadow strength is **Confirm**.

Theme-level dark values include `alchemy_bg #1E1815`, `alchemy_bg_deep #130E0C`, `alchemy_surface #2A201A`, and `alchemy_surface_alt #352922` (`values-night/themes.xml`). Use these for theme-aware Material surfaces. Use the Settings panel asset when reproducing the benchmark panel.

### Light mode: Download page reference

The light page uses `drawable/bg_page.xml` and theme values in `values/themes.xml`:

- Page gradient: `#EFE2C6` → `#E6D3AE` → `#DBC295`.
- Parchment tile alpha `0.30` and a warm radial highlight beginning at `#28FFF4D8`.
- Theme background token `alchemy_parchment_dark #DFCAA2`; theme surface `alchemy_parchment #F1E4CA`; lighter surface `alchemy_parchment_light #F5E9D0`.
- Download task cards use `Widget.Alembic.ParchmentCard`: parchment fill, `6dp` corner radius, `1.5dp` brass stroke, `6dp` elevation and `8dp` max elevation. `item_download.xml` adds a `4dp` inset brass line over the parchment surface.
- Primary text is ink (`alchemy_ink #2B1E16`); secondary text uses `alchemy_ink_soft #4E3A2A` or `alchemy_ink_muted #6E5A49`.

This palette is the requested light-mode reference for other pages. It is not a request to place every page inside a download task card.

## Typography

Typography is a hierarchy, not a single font or size:

| Role | Source-backed treatment |
| --- | --- |
| Page title | `TextAppearance.Alembic.PageTitle`: generic Android `serif`, bold, `22sp` default. Settings overrides to `20sp`; Download and file-management headers commonly override to `17sp`. |
| Page subtitle | `TextAppearance.Alembic.PageSubtitle`: `10sp`, letter spacing `0.08`, theme subtitle color. Individual headers override letter spacing/size. |
| Section title | `TextAppearance.Alembic.SectionHeader`: serif bold, `14sp`, primary color. |
| Parchment card title | Serif bold, `15sp`, ink. |
| Parchment card body/meta | `13sp` ink-soft and `11sp` muted ink. |
| Settings row label/value | `14sp`; values are bold brass pale. The row labels use the platform default sans family. |
| Numeric telemetry | Monospace is explicitly used for download rate and several detail metrics. |

The `styles.xml` comment mentions Cinzel/Noto Serif SC as prototype references, but the runtime family is the generic Android `serif`. No bundled font asset was found. Exact font face and weight rendering across devices are **Confirm**.

## Layout rhythm and geometry

The values below describe the Settings reference layout, not universal page dimensions:

- Scroll content padding: start/end `12dp`, top `16dp`, bottom `24dp`.
- Header emblem: `34dp`; icon `18dp`; title group gap `10dp`.
- Section-to-section top gap: `18dp`; section header to panel gap: `8dp`.
- Settings panel inner padding: `15dp`.
- Successive setting rows add `8dp` top padding; explanatory note uses `6dp` top margin.
- Flourish: `18dp × 12dp`, `5dp` after label; section rule is `1dp` with `10dp` preceding gap.

Keep spacing tied to a component or page composition. Do not infer a universal 8dp grid from the screenshot; the source also intentionally uses `5dp`, `6dp`, `10dp`, `12dp`, `15dp`, `16dp`, `18dp`, and `24dp` values.

## Shape, borders, and depth

- The Settings panel is nearly square-cornered (`4dp`) and framed with nested strokes and corner hardware.
- The light Download task card is softly rounded (`6dp`) with an inset brass line.
- Controls have their own shapes: Settings numeric readout `4dp`, button `10dp` in `Widget.Alembic.Button`, search field `12dp`, status pill `20dp`, and filter chip `9dp`.
- Do not globally round all components to one radius.
- Settings depth comes from gradient and layered metal artwork. Download cards can use the `6dp` Material elevation defined by `Widget.Alembic.ParchmentCard`.
- No generic drop shadow should be added to Settings panels without new screenshot or source evidence.

## Icon and navigation treatment

- Header emblems are circular radial-gradient badges with a `1.5dp` brass stroke (`bg_emblem`). Settings uses a `34dp` badge with an `18dp` icon.
- Download utility buttons are `36dp` circular controls with `8dp` padding and theme-aware brass tint (`bg_icon_circle_dark`, `albChipBg`, `albChipStroke`, `albIconTint`).
- The shared bottom bar is oak and brass: `bg_nav` uses `alchemy_nav_bg #1A1411`, oak texture alpha `0.45`, and a `1dp` top line. Each tab reserves a `52dp × 25dp` icon pill; icons are `19dp`, labels `10.5sp`.
- Selected navigation uses a translucent brass pill (`bg_nav_pill_active`); inactive color is `alchemy_nav_inactive #8C7A62`.
- Icon glyphs are tinted to brass or ink according to the surface. Exact pictogram shapes are defined by the vector drawables; do not replace them with unrelated emoji or system symbols.

## Global rules versus page composition

**Global visual rules:** the two mode palettes, brass/ink/paper roles, title and body hierarchy, paired status colors, layered-material depth, icon treatment, and shared bottom navigation.

**Page-specific composition:** Settings' section ordering and mechanical control rows; Download's search/status rail and task list; Stats' metric/trend grouping; file detail's property sheet. Keep these page structures aligned to their tasks. Reuse the material and component rules, not the Settings layout itself.

## Confirm before standardizing

- Exact pixel-to-dp correspondence from the Settings screenshot.
- Settings panel outer shadow/elevation, since no elevation is declared on the panel drawable/layout.
- Runtime serif face on each Android vendor/device.
- Whether system bars should remain the dark oak treatment in light mode; the host helper selects icon contrast by mode and draws transparent bars over app content.
- Whether the parchment alert-dialog surface should remain parchment in dark mode. `ThemeOverlay.Alembic.Dialog` currently pins it to parchment in both themes.

