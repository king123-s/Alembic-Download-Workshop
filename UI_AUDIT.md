# UI Audit

## Scope and authority

The approved File Management screenshots are the global light/dark visual reference. They show one page in multi-selection mode, so their visual language applies across the app while their page structure remains File Management-specific.

- **Light:** aged parchment surfaces, dark umber text and antique brass frames.
- **Dark:** deep oak surfaces, parchment-colored text, bright brass edges and restrained teal accents.

This audit compares source resources with that contract. Screenshot pixel sizes are not treated as dp, and screenshot-only color/effect values remain **Confirm**.

## Page findings

| Priority | Page / surface | Current source evidence | Difference from the approved reference | Review target |
| --- | --- | --- | --- | --- |
| P0 | File Management | activity_file_management.xml uses mode-aware page/search/chip colors and a theme-aware count strip. item_file.xml uses the shared bg_archive_card surface, theme-aware text and 42dp type badge. FileAdapter.kt uses the wax-seal selector and paired selected-frame colors. The selection dock has oak/brass night drawables. | DARK now uses oak file cards with parchment text and brighter brass controls. The file-type badge remains a rounded square rather than the screenshot's compass medallion; exact selected glow and corner engraving still need a device capture. | Compare both modes at the same device size, checking card/text contrast, type badge legibility, selected state, count strip and dock. Preserve the current list/actions layout and behavior. |
| P1 | Settings | fragment_settings.xml uses mode-aware bg_settings_page/bg_settings_panel aliases, theme-aware text colors, three 142dp appearance cards, and Widget.Alembic.SapphireRadioButton with AppCompat buttonCompat for theme and download-strategy choices. | LIGHT now has stronger parchment grain on panels/cards and a soft warm wash; the slider, switch and stepper faces carry restrained grain while keeping their brass gradients. DARK keeps the prior control faces and oak/brass surfaces. Appearance selection has a wax-seal mark plus the blue sapphire cabochon; Download Strategy uses the same selector. Device rendering has not been checked against a fresh capture. | Compare both modes on-device: check card text fit at narrow widths, grain strength under actual display density, selected/unselected radio contrast, touch/accessibility behavior, and panel ornament rendering. Preserve theme switching and connection-strategy behavior. |
| P1 | Download home | fragment_download_home.xml uses mode-aware bg_page; item_download.xml uses shared bg_archive_card surfaces with parchment in LIGHT and oak/brass in DARK, plus a brighter selected face and frame in both modes. | The task-card surfaces now follow the parchment/oak pairing. Fresh device captures have not been checked. | Compare selected and unselected card contrast, marker and progress legibility in both modes. Preserve the download layout and primary-button behavior. |
| P1 | Stats / ledger home | Stats uses bg_page, but several panels and Canvas colors are fixed dark/pale. AlchemyGaugeView, RingFlowGaugeView and DownloadBarChartView paint their own colors. | LIGHT can mix parchment page with dark panels and pale labels. Some dark panels use rounded corners/rivets instead of the screenshot's beveled archive-frame language. | Use parchment and ink across LIGHT; use oak, brass and parchment text in DARK. Update custom chart/gauge colors per mode without changing the statistics layout. |
| P1 | Download history / speed history | activity_ledger_history.xml uses bg_history_frame aliases: light maps to bg_panel, dark to bg_settings_panel. Text uses theme attributes. The page has search/date controls, summary, grouped downloads, recent speed, speed rows and a chart. | The mode surface mapping is in place. Exact match to the supplied screenshots has not been confirmed with a rendered build. | Review on a device against the reference: framed surfaces, selected tabs, file medallions, status capsules, row spacing and speed chart. Keep the page-specific order and controls. |
| P2 | Download detail | activity_download_detail.xml uses dark arcane/telemetry surfaces and fixed light text over the mode-aware page. | The detail hierarchy is distinct, but LIGHT can retain dark panels while DARK has stronger glow/radius than the file-management reference. | Keep the telemetry layout. Use parchment/ink surfaces in LIGHT and restrained oak/brass depth in DARK. Confirm the hero surface from a page screenshot. |
| P2 | File detail | activity_file_detail.xml uses parchment-oriented property cards and ink styles. | LIGHT aligns with the approved palette. DARK can retain paper cards on oak. | Keep the property-sheet layout and provide a dark counterpart for its cards and text. |
| P2 | Add-download and confirm sheets | sheet_add_download.xml and dialog_download_confirm.xml do not define a complete mode-specific root surface. ThemeOverlay.Alembic.BottomSheet is not wired to the sheet classes. The alert dialog theme uses parchment in both modes. | Final modal surface and dark-mode text treatment are not established by these layouts. | Apply the same parchment/oak split after checking the actual modal implementation in both themes. |
| P3 | Shared bottom navigation | activity_download.xml uses an 82dp container with a 68dp framed rail, mode-specific parchment/oak texture, brass edge and rivets. All three destinations share an icon-and-label layout; DownloadActivity.kt highlights only the active icon and keeps route/inset handling. | No block selection background or center medallion remains. Fresh device captures have not been checked. | Compare icon size and label alignment across all three destinations in LIGHT and DARK. Preserve icon feedback, tap targets and system-inset handling. |
| P3 | System bars | enableWorkshopEdgeToEdge() chooses system icon contrast from app mode and leaves bars transparent over app content. | The screenshots show status-bar appearances, but do not establish a separate app-controlled bar surface or dp values. | Keep system icons legible over each page background; do not extract a new bar token from screenshot pixels. |

## Cross-page consistency checks

### Surface pairing

- Light pages use parchment backgrounds/cards with brown ink.
- Dark pages use oak backgrounds/cards with parchment text.
- Keep card contrast and border vocabulary consistent within a mode. Avoid mixing dark-only panels into light screens or leaving parchment task cards as the primary dark surface.
- Page composition stays specific to the page. Use the File Management screenshots as material and state references, not a layout template.

### State and interaction

- Use mode-paired status tokens: status_* on parchment and status_*_bright on oak.
- The selected state must have both a clear selection indicator and a stronger card edge/surface.
- Reserve red for delete/failure and use teal for active/flow accents.
- Keep disabled operations visibly disabled while maintaining legibility.

### Source references

- app/src/main/res/layout/activity_file_management.xml and item_file.xml
- app/src/main/java/com/example/downloadmanager/ui/files/FileAdapter.kt and FileManagementActivity.kt
- app/src/main/res/drawable/bg_page.xml, drawable-night/bg_page.xml, bg_parchment_surface.xml, fg_card_inset.xml, bg_settings_panel_light.xml, bg_settings_panel_dark.xml, bg_panel_forged.xml, bg_selection_bar.xml and bg_tag_flavor.xml
- app/src/main/res/values/colors.xml, values/themes.xml, values-night/themes.xml, values/styles.xml, color/bookmark_*.xml and color-night/bookmark_*.xml
- app/src/main/res/layout/fragment_settings.xml, fragment_download_home.xml, item_download.xml, fragment_stats.xml, activity_ledger_history.xml and activity_download_detail.xml
- app/src/main/java/com/example/downloadmanager/ui/history/LedgerHistoryActivity.kt, ui/detail/SpeedChartView.kt, ui/common/AlchemyGaugeView.kt, RingFlowGaugeView.kt and DownloadBarChartView.kt
- User-provided File Management light and dark screenshots, plus earlier Settings and history references in this conversation.

## Review order

1. Bring File Management's dark cards, medallions, selection marker and action dock in line with the two approved screenshots.
2. Verify Settings' parchment/brass LIGHT and oak/brass DARK presentation, theme cards and radio selector states at narrow widths.
3. Add dark oak counterparts for Download task cards and file-detail property cards.
4. Resolve stats/ledger fixed colors and Canvas paint differences by mode.
5. Review detail and modal surfaces without changing their business layouts.
6. Capture screenshots in both modes before assigning exact values to screenshot-only glows, ornament sizes or shadows.
