# Reusable UI Components

## Evidence key

- **Screenshot standard** records a visible relationship in the approved File Management light/dark pair. Exact screenshot-only dimensions and colors stay **Confirm**.
- **Source standard** records dimensions or colors that can be read from Android XML, drawables, styles or view code.
- When source and screenshot differ, the screenshot is the target appearance and the difference is listed in UI_AUDIT.md. The screenshots define visual language, not a universal page layout.

## Shared surfaces

### Page background

**Light:** warm parchment field with visible paper fiber, aged edge variation and a soft highlight.

**Dark:** deep oak field with visible horizontal grain and restrained warm light.

**Source evidence:** drawable/bg_page.xml and drawable-night/bg_page.xml. The light file uses a parchment tile at alpha 0.30; the night file uses oak at alpha 0.38 and a bottom vignette.

### Brass frame and inset

Use a clear material face, an outer brass edge and (where the reference shows it) a finer inner line or corner engraving. Light mode uses worn gold over parchment; dark mode uses brighter brass over oak. Do not apply one corner radius across all families.

**Source evidence:** bg_parchment_surface.xml, fg_card_inset.xml, bg_settings_panel_light.xml, bg_settings_panel_dark.xml, bg_panel_forged.xml, Widget.Alembic.ParchmentCard.

## File Management reference components

### Header and search action

- Screenshot standard: compact header, circular brass back control, bold selection count and a small ornamental rule/flourish. The normal browsing header can retain its own title and actions.
- Source standard: File Management action buttons are 36dp, use 8dp icon padding and a theme-aware circle from bg_icon_circle_dark. The selection title is 17sp.
- The screenshot's selection-title flourish is visible but is not present in the current selectionHeader XML. Its exact asset size and spacing are **Confirm**.

**Evidence:** activity_file_management.xml, bg_icon_circle_dark.xml, TextAppearance.Alembic.PageTitle.

### Inset search field

- Parchment mode: light inset with antique-brass edge and brown magnifier/hint.
- Oak mode: dark inset with brass edge and pale-brass magnifier/hint.
- Current source shape has a theme-backed fill/stroke, 1dp border and 12dp radius. File Management sets it to 40dp high, with 12dp start/end padding and 8dp icon gap.
- Screenshot corners look more framed and engraved than the current simple rounded rectangle; exact light/dark ornamental treatment is **Confirm**.

**Evidence:** activity_file_management.xml, bg_search_field.xml, values/themes.xml, values-night/themes.xml.

### Bookmark category tabs

- Use compact, horizontally scrollable bookmark-like filters. Keep selected and unselected states clear in both themes.
- Current source uses a 30dp minimum chip height, 9dp radius, 1dp stroke, 6dp horizontal spacing and 11dp text padding. Colors change through bookmark_bg, bookmark_stroke and bookmark_text selectors.
- The approved screenshots show bevelled brass tabs with more angular ornamental ends. Preserve this shape language when aligning the drawable; do not interpret the screenshot pixels as dp.

**Evidence:** activity_file_management.xml, Widget.Alembic.BookmarkTab, color/bookmark_*.xml and color-night/bookmark_*.xml.

### File count / size strip

- Keep the count compact and separate from file cards. It is a low-emphasis status strip, not a full card.
- Current source uses bg_tag_flavor, 16dp horizontal margins, 10dp horizontal padding, 7dp vertical padding, a 14dp folder icon and 12sp bold text.
- The light screenshot shows a subtle parchment strip; the dark screenshot shows a dark transparent strip with a brass edge. The current bg_tag_flavor is a fixed translucent brown and has no mode-specific outline.

**Evidence:** activity_file_management.xml, bg_tag_flavor.xml.

### File record card

- Screenshot standard: one broad archival card per item, ample vertical breathing room, an ornate brass frame and distinct light/dark surface. File name is the strongest line; size and modified time stay quieter.
- File identity sits in a circular compass-style medallion. Its center symbol changes by file type (document, video, potion/generic). Preserve the recognizable symbol and the shared medallion silhouette.
- Source standard: item_file.xml uses a 42dp rounded-square type badge, a 24dp icon, 12dp text gap and 5dp card margins. Widget.Alembic.ParchmentCard supplies a 6dp radius, 1.5dp stroke and 6dp elevation. bg_archive_card switches the card face from parchment to oak without changing layout dimensions.
- The source component still uses a rounded-square type badge instead of the screenshot's compass medallion. Keep the existing size and shape consistent across themes.
- File name/meta source styles are 15sp bold serif and 11sp muted ink.

**Evidence:** item_file.xml, FileAdapter.kt, Widget.Alembic.ParchmentCard, bg_parchment_surface.xml, fg_card_inset.xml, TextAppearance.Alembic.CardTitle and CardMeta.

### Selection marker and selected card

- Screenshot standard: selected rows use a red wax-seal check at the leading edge; unselected rows use a brass ring. The whole card gains a stronger frame and selected-state illumination.
- Source standard: FileAdapter shows the wax-seal selector and sets selected-card stroke to brass at 2.5dp in LIGHT or status_downloading_bright at 2.5dp in DARK; unselected stroke is alchemy_brass at 1.5dp.
- The source check control and selected glow do not match the screenshot treatment. Exact wax-seal drawable and teal corner-light values are **Confirm** until sourced from assets or an approved implementation.

**Evidence:** item_file.xml, FileAdapter.kt and the user-provided File Management screenshots.

### Multi-selection action dock

- Screenshot composition: two rows of three framed actions, followed by a wide cancel-selection control. Destructive action uses a red accent; other actions use brass/ink/paper according to mode.
- Current source has six equally weighted actions in a 2×3 grid, 18dp icons, 10.5sp bold labels, 6dp gaps, 6dp item vertical padding and a full-width cancel action. The panel uses bg_selection_bar and declares 8dp elevation.
- Current action tiles reuse bg_nav_pill_active and fixed alchemy_ink labels/icons, so they do not switch to the screenshot's parchment treatment in light mode or gold-on-oak treatment in dark mode. The screenshots' engraved rectangular tile frame and exact highlight are **Confirm** as source values.
- Keep the actions and enable/disable behavior page-specific. Do not use this dock as the app's global navigation bar.

**Evidence:** activity_file_management.xml, FileManagementActivity.kt, bg_selection_bar.xml and bg_nav_pill_active.xml.

## Cross-page components

### Status and alert colors

- On parchment, use the dark-ink status token. On oak, use its brighter counterpart.
- Red is reserved for failure/delete. Teal is reserved for active or positive network flow and small liquid accents.
- Success/complete surfaces should keep label, fill and outline readable in both modes. A single fixed fill should not be reused across parchment and oak.

**Evidence:** colors.xml, TaskUi.kt, bg_speed_pill.xml.

### Search and utility icon buttons

- Use circular brass-rimmed touch targets for back, search, sort and refresh. Their face and icon tint follow the active mode.
- The file-manager source uses 36dp buttons with 8dp icon padding. bg_emblem is the larger radial title badge, not the default background for every utility action.

**Evidence:** activity_file_management.xml, bg_icon_circle_dark.xml, bg_emblem.xml, attrs.xml.

### Workshop bottom navigation

- Keep the three destinations in a full-width framed rail with the same icon-and-label placement for Download, ledger and Settings.
- LIGHT uses parchment grain inside layered brass edging; DARK uses oak grain and brighter brass. Rivets follow the same mode materials.
- The active route highlights its icon only; labels stay muted and no destination gets a selected tile background.
- Source dimensions are an 82dp navigation container, 68dp rail, 56dp × 42dp icon slots, 36dp icons and 15sp labels. Screenshot-only flourishes and image proportions are **Confirm**.

**Evidence:** activity_download.xml, DownloadActivity.kt, bg_nav.xml, drawable-night/bg_nav.xml and the supplied light/dark navigation prototype.

### Settings forged panel

- Dark mode: oak gradient, subtle grain, brass outer stroke, inset hairline, four corner armor pieces and rivets.
- Light mode: parchment gradient with a stronger paper-fiber overlay (0.28 alpha) and a faint warm frosted wash, brass frame, inset hairline, corner armor and rivets.
- Both variants use 4dp corners, a 1.5dp outer stroke, a 0.7dp inset, 28dp corner armor and 8dp rivets. Neither drawable declares elevation.
- `bg_settings_panel` resolves to the parchment variant in LIGHT and the forged oak variant in DARK. `bg_settings_page` follows the same mode mapping.

**Evidence:** bg_settings_panel_light.xml, bg_settings_panel_dark.xml, settings_drawables.xml, values-night/settings_drawables.xml, bg_panel_corner_rivet.xml and fragment_settings.xml.

### Appearance choice card

- Settings presents System, Light and Dark as three equal-width cards, each 142dp tall, with a 7dp gap and 9dp internal padding.
- Each card has a 48dp theme emblem, title and subtitle. The selected card receives the selected frame and a red wax-seal check; its radio state also shows the teal glass cabochon.
- The card layout stays fixed while its face, emblem and selection frame switch between parchment/brass and oak/brass variants.
- Light cards use a 0.29-alpha parchment tile when unselected and 0.24 on the selected gold face. The stepper's wood housing/buttons and parchment readout also receive subtle tile overlays.

**Evidence:** fragment_settings.xml, SettingsFragment.kt, bg_theme_choice.xml, bg_theme_choice_selected.xml and their drawable-night variants.

### Brass controls

- Slider: recessed brass rail, engraved ticks and coin-like thumb. BrassSliderView prefers 260dp × 48dp; rail 18dp high and thumb radius 15dp.
- Stepper: joined minus/readout/plus housing; button 30dp, value plate 58dp, 2dp gaps, 38dp total height.
- Switch: 68dp × 44dp control, 56dp × 28dp track and 10.5dp thumb radius.
- Radio: 32dp checked blue sapphire glass cabochon in a brass bezel; 32dp unchecked brass ring with a theme-surface center. `Widget.Alembic.SapphireRadioButton` binds the selector through AppCompat `buttonCompat` and clears framework/AppCompat tint. The selector is shared by Download Strategy and the appearance cards.
- In LIGHT, slider and switch tracks keep their brass gradients and receive a restrained oak-grain overlay (38/255 paint alpha). Light stepper housing/buttons use oak tile and the value plate uses parchment fiber; DARK keeps its previous control faces.

These are Settings-specific control shapes. Preserve the mode and connection strategy choices, card-wide touch target, and accessible labels; do not flatten them into generic Material controls.

**Evidence:** BrassSliderView.kt, BrassStepperView.kt, BrassSwitchView.kt, Widget.Alembic.SapphireRadioButton, bg_radio_checked.xml, bg_radio_unchecked.xml, selector_brass_radio.xml and fragment_settings.xml.

### Ledger history panels

- bg_history_frame maps to light bg_panel and dark bg_settings_panel.
- History toolbar actions are 38dp; search is 42dp. Downloads align date range beside search; speed history stacks it beneath.
- The summary has three equal metric columns in a 122dp minimum-height frame. Speed history adds the latest result, gauge rows and a teal point/grid chart.
- Download rows use a 40dp brass well, filename/meta hierarchy, outlined state capsule and month header ornament.

**Evidence:** activity_ledger_history.xml, LedgerHistoryActivity.kt, values/history_drawables.xml, values-night/history_drawables.xml and SpeedChartView.kt.

### Bottom navigation

The host currently uses a fixed dark oak rail with a brass top seam and selected pill in both themes. The supplied File Management selection screenshots do not show this rail, so its light-mode appearance is not reconfirmed by the new global reference.

**Evidence:** activity_download.xml, DownloadActivity.kt, bg_nav.xml, bg_nav_top_line.xml and bg_nav_pill_active.xml.

### Detail telemetry well and modal surfaces

bg_metric_well and bg_arcane_chamber are dark recessed/detail surfaces. The existing Material alert dialog theme pins its surface to parchment in both modes. These are not defined by the File Management screenshots; use a mode counterpart only when supported by a page reference or source evidence.

**Evidence:** activity_download_detail.xml, bg_metric_well.xml, bg_arcane_chamber.xml, values/styles.xml and the dialog classes.
