# UI Audit

## Scope

This audit compares current page resources with the requested two-mode contract:

1. **Dark mode:** preserve the approved Settings page's dark oak and brass treatment.
2. **Light mode:** use the Download page's parchment palette and card treatment.

Each page keeps its own information layout. The audit concerns visual language, mode mapping and reusable component treatment only. It does not authorize or describe source edits.

## Page findings

| Priority | Page / surface | Current implementation evidence | Difference from the mode contract | Review target |
| --- | --- | --- | --- | --- |
| P0 | Settings | `fragment_settings.xml` uses `bg_settings_page` and `bg_settings_panel`; row and section text uses fixed `alchemy_text_*`/`alchemy_brass_pale`. Those drawables have no light variants. | It matches the dark benchmark, but remains dark when LIGHT is selected. | Preserve the current dark appearance exactly. For LIGHT, map the existing content to the Download page's `bg_page`, parchment panel/card, ink text and light status colors. Keep the Settings control layout. |
| P1 | Download home — light | `fragment_download_home.xml` uses theme-resolved `bg_page`, theme-backed search/status colors, and the download task row structure in `item_download.xml`. This is the requested light-mode palette/layout reference. | The page itself is a strong light reference. Several task assets are fixed parchment, so the dark version remains light-card based. | Keep this light appearance as the source for other light pages. Build a dark surface mapping for the task card if dark mode must match Settings; keep the file/potion/progress/action arrangement unchanged. |
| P1 | Stats / ledger home | Root uses `bg_page`, but metric panels use fixed-dark `bg_panel_forged`; titles/values use fixed pale `alchemy_text_title`, `alchemy_text_muted`, and `alchemy_brass_pale`. The custom gauges/charts draw fixed colors in `AlchemyGaugeView`, `RingFlowGaugeView`, and `DownloadBarChartView`. | LIGHT gets a parchment page behind dark panels and pale-on-dark text. This is a mixed mode treatment. Dark panels also use `12dp` corners and round rivets, unlike the Settings panel's `4dp` corners and armored corners. | DARK may retain dark instrument panels but should reuse the Settings palette and metal edge vocabulary. LIGHT needs parchment cards, ink typography, and chart/gauge colors chosen for light contrast. Keep the compact metric and trend layout. |
| P1 | Download history / speed history | `activity_ledger_history.xml` uses theme-selected `bg_history_frame` surfaces (`bg_panel` in LIGHT, `bg_settings_panel` in DARK), theme-backed type colors, a 40dp brass file well, outlined status pills and mode-aware controls. `SpeedChartView` draws the history grid and sample points when used here. | The current resource mapping follows the two-mode contract. Screenshot fidelity still needs a device capture because an Android build could not be run in the available environment. | Compare the rendered 360–400dp device view with both prototypes. Keep the downloads search/date row horizontal, speed search/date controls stacked, and retain the page-specific summary/latest/list/trend order. |
| P1 | Download detail | Root uses `bg_page`; detail content uses `Widget.Alembic.DarkCard`, `bg_arcane_chamber`, and `bg_mono_box`, with fixed light text. | The center readout and information cards remain dark when the root becomes parchment. This is a clear mixed-mode surface. Dark-mode dark cards are close in color but use a `16dp` card radius and arcane glows that are not in the Settings benchmark. | Preserve the detail page's data hierarchy. Use the dark material treatment in DARK; LIGHT needs parchment/ink surfaces or a source-backed light detail-card treatment. The exact light hero treatment is **Confirm**. |
| P2 | File management | Root is `bg_page`; search field and icon tint use theme attributes; category chips use `bookmark_*` selectors with `color-night` variants. File rows use `Widget.Alembic.ParchmentCard` and `bg_parchment_surface`. | The LIGHT implementation is largely consistent with Download. In DARK, file rows stay parchment while the reference Settings surface is dark oak. Some controls therefore switch mode while cards do not. | Keep search, selection and category behavior/layout. Check that dark file rows adopt the approved Settings dark palette; retain the parchment file row as the light variant. Review selection bar contrast against both page surfaces. |
| P2 | File detail | Root is `bg_page`; property cards use `Widget.Alembic.ParchmentCard`, `bg_parchment_surface`, and ink-oriented `CardTitle`/`CardBody` styles. | The light version aligns with Download. The card and text remain parchment/ink in DARK. | Keep its file-property layout. Use a Settings-palette dark counterpart and retain the current parchment surface for LIGHT. |
| P2 | Add-download and confirm sheets | `sheet_add_download.xml` and `dialog_download_confirm.xml` have form spacing and Material inputs but no root background drawable or explicit type colors. A transparent `ThemeOverlay.Alembic.BottomSheet` is defined in `styles.xml`, but repository search found no reference to it in the app theme or the two dialog classes. | Final sheet background and inherited input/button colors are not established by the inspected layout; there is no verifiable single dark/light sheet standard. | Confirm the intended sheet backdrop against a screenshot before setting a norm. The existing `ThemeOverlay.Alembic.Dialog` is wired for Material alert dialogs and pins the dialog surface to parchment in both modes; confirm that this is wanted for DARK. |
| P3 | Shared bottom navigation | `activity_download.xml` and `bg_nav.xml` provide fixed dark oak, a `1dp` brass top line, three tabs, and a translucent selected brass pill. `DownloadActivity` updates active/inactive tint. | No mismatch with the supplied Download screenshot's dark lower rail. It intentionally stays dark over a light page. | Treat it as a shared, fixed dark shell component in both modes. Keep its proportions and active-state contrast. |
| P3 | System bars | `enableWorkshopEdgeToEdge()` uses transparent bars and chooses light/dark system icon treatment from the app theme. | The bar surface is the page behind it, not an independent Settings-panel surface. Screenshot-dependent exact status bar background is not defined by app XML alone. | Keep icon contrast mode-aware. Do not infer a new bar color from the screenshot's OS status area. |

## Cross-page patterns to resolve during implementation

### Fixed colors inside otherwise theme-aware screens

`bg_page` has default parchment and `drawable-night/bg_page` has oak, but fixed drawables and fixed color references do not switch with that root. Audit these references before claiming a page supports both modes:

- `bg_settings_page` / `bg_settings_panel`: intentionally fixed dark Settings benchmark assets, no light counterpart.
- `bg_panel_forged`: fixed dark oak with 12dp radius and round rivets.
- `bg_settings_panel`: fixed dark oak with 4dp radius and clipped corner armor.
- `bg_history_frame`: maps to the parchment `bg_panel` in LIGHT and armored `bg_settings_panel` in DARK.
- `bg_arcane_chamber`, `bg_mono_box`, `bg_metric_well`: dark detail surfaces.
- Fixed `alchemy_text_title`, `alchemy_text_muted`, and `alchemy_brass_pale` labels on light backgrounds.
- Canvas colors in `AlchemyGaugeView`, `RingFlowGaugeView`, and `DownloadBarChartView`; layout/theme changes do not recolor their internal paints.

Prefer theme-backed attributes where an existing component already provides them (`albPageTitle`, `albPageSubtitle`, `albDivider`, `albChipBg`, `albChipStroke`, `albIconTint`). Where the shape itself changes by mode, select the mode-specific drawable instead of changing only text tint.

### Parchment and dark cards

Parchment is a deliberate content surface in the Download page (`Widget.Alembic.ParchmentCard` and `bg_parchment_surface`). It is not automatically the correct card in DARK under the new user requirement. Conversely, the Settings panel is not the correct default for every LIGHT page. Maintain separate dark/light component variants while leaving each page's layout and information hierarchy intact.

### Geometry and screenshots

The Settings screenshot establishes the visual relationship of oak, metal outlines, inset lines, hardware and type. XML gives exact dp for the Settings layout and custom controls. Do not measure screenshot pixels and convert them to dp without device density metadata. Do not add card elevation to `bg_settings_panel`; its source uses drawable layers and declares no elevation.

## Review order

1. Verify Settings LIGHT mapping because the user explicitly calls for two distinct mode looks.
2. Resolve remaining stats mixed surfaces and fixed Canvas colors; review history screenshots against the prototypes.
3. Resolve dark variants for parchment file/task cards while protecting the Download light reference.
4. Resolve detail telemetry panels and modal backdrop with a screenshot or a new approved reference.
5. Keep file-management controls and the shared bottom bar aligned after the mode-specific surfaces are assigned.

## Source references reviewed

- `app/src/main/res/layout/fragment_settings.xml`
- `app/src/main/res/layout/fragment_download_home.xml`, `item_download.xml`, `item_file.xml`
- `app/src/main/res/layout/fragment_stats.xml`, `activity_ledger_history.xml`
- `app/src/main/res/layout/activity_download_detail.xml`, `activity_file_management.xml`, `activity_file_detail.xml`
- `app/src/main/res/layout/sheet_add_download.xml`, `dialog_download_confirm.xml`, `activity_download.xml`
- `app/src/main/res/values/colors.xml`, `values/themes.xml`, `values-night/themes.xml`, `values/styles.xml`, `values/attrs.xml`
- `app/src/main/res/drawable/bg_settings_page.xml`, `bg_settings_panel.xml`, `bg_panel_forged.xml`, `bg_page.xml`, `drawable-night/bg_page.xml`, `bg_panel.xml`, `drawable-night/bg_panel.xml`
- `app/src/main/res/values/history_drawables.xml`, `values-night/history_drawables.xml`, `bg_history_file_well.xml`, `ic_speed_gauge.xml`
- `app/src/main/java/com/example/downloadmanager/ui/settings/BrassSliderView.kt`, `BrassStepperView.kt`, `BrassSwitchView.kt`, `ui/common/AlchemyGaugeView.kt`, `RingFlowGaugeView.kt`, `DownloadBarChartView.kt`
- `app/src/main/java/com/example/downloadmanager/ui/history/LedgerHistoryActivity.kt`, `ui/detail/SpeedChartView.kt`
- User-provided Settings benchmark screenshot and Download-page light reference screenshot in this conversation.

