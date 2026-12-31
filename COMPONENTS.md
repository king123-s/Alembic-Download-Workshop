# Reusable UI Components

This inventory describes component shapes and behaviors already supported by the project. It does not prescribe a new page layout. When a page needs a component, use its mode-appropriate surface and type treatment from [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md).

## Settings benchmark components

### Workshop page header

**Visual standard:** circular dark radial badge, thin brass outline, centered line icon; serif bold title; compact letter-spaced English subtitle. In Settings the badge is `34dp`, icon `18dp`, title `20sp`, subtitle `10sp`, and title group gap `10dp`.

**Evidence:** `fragment_settings.xml`, `bg_emblem.xml`, `ic_settings.xml`, `TextAppearance.Alembic.PageTitle`, `TextAppearance.Alembic.PageSubtitle`.

**Mode rule:** the Settings screenshot is the dark benchmark. The badge drawable references dark theme tokens directly and has no light counterpart. For light pages use the header treatment already present in `fragment_download_home.xml`: theme-aware text colors and the same emblem size family. Exact light Settings badge treatment is **Confirm**.

### Section heading and rule

**Visual standard:** serif bold label in brass, followed by the small diamond/flourish vector and a thin horizontal brass line that fades out. The Settings implementation uses an `18dp × 12dp` ornament, `5dp` label gap, `10dp` before a `1dp` rule. Sections start `18dp` after the preceding block; the panel starts `8dp` below the heading.

**Evidence:** repeated section rows in `fragment_settings.xml`; `bg_section_flourish.xml`; `bg_section_rule.xml`; `TextAppearance.Alembic.SectionHeader`.

**Use:** section ordering and label content remain page-specific; the heading/rule treatment is reusable.

### Forged Settings panel

**Visual standard:** dark timber gradient, faint repeated oak grain, brass outer frame, inset hairline, four corner plates and rivets. The reference XML declares a `4dp` outer radius, `1.5dp` outer stroke, `0.7dp` inset stroke, `28dp` corner-armor assets, and `8dp` rivets. Settings content uses `15dp` internal padding.

**Evidence:** `bg_settings_panel.xml`, `bg_panel_corner_rivet.xml`, repeated `fragment_settings.xml` panel blocks.

**Mode rule:** use this exact panel in dark Settings. It is fixed dark and is not the light Download card. Light panels should use the Download-side parchment surface (`bg_panel.xml`/`Widget.Alembic.ParchmentCard`) when the content is on a light page.

### Brass slider

**Visual standard:** recessed horizontal brass rail with a filled metal section, evenly placed engraved ticks and a coin-like thumb with rim and center screw. `BrassSliderView` prefers `260dp × 48dp`; its rail is `18dp` high, horizontally inset `13dp`, and the thumb radius is `15dp`. The class draws a nested dark track, brass fill, ticks, radial metal thumb and screw highlights. Value and label stay outside the rail in the Settings layout.

**Evidence:** `ui/settings/BrassSliderView.kt`; `fragment_settings.xml` declares `48dp` height.

**Use:** preserve min/max/step semantics and provide a meaningful accessibility range, as the existing view does. Do not make a separate flat Material slider lookalike for the same settings role.

### Joined brass stepper

**Visual standard:** one housing with minus, light parchment readout, plus; shared alignment and metallic edge layers. Each button is `30dp` wide, the value plate `58dp`, button/readout gaps `2dp`, and total height `38dp`. The custom view sets `2dp` elevation.

**Evidence:** `BrassStepperView.kt`, `bg_stepper_housing.xml`, `bg_stepper_button.xml`, `bg_stepper_readout.xml`.

**Content:** plus/minus are bold, approximately `20–21sp`; the center value is serif bold `14sp` in ink. The exact supported range is a setting concern, not a component style token.

### Brass toggle

**Visual standard:** compact capsule-shaped dark inset track, gold edge and a spherical metal knob; enabled state adds a warm glow. The custom view measures `68dp × 44dp`, draws a `56dp × 28dp` track and a knob with `10.5dp` radius.

**Evidence:** `BrassSwitchView.kt`; the control is used by Settings for adaptive, Wi-Fi, notifications and classification options.

**Use:** preserve its switch semantics, checked state, touch feedback and accessibility class. Do not substitute a rectangular checkbox for a binary setting.

### Brass radio selector

**Visual standard:** circular coin well. Checked state has a lit gold center and radial glow; unchecked state is a dark inset circle with brass rim. These are layered drawables rather than a platform default radio glyph.

**Evidence:** `selector_brass_radio.xml`, `bg_radio_checked.xml`, `bg_radio_unchecked.xml`; `fragment_settings.xml` uses this for connection strategy and theme mode.

**Mode caution:** both assets are fixed dark-metal artwork. The Settings screenshot establishes their dark appearance; a light-mode selector treatment is **Confirm** rather than a guessed inverse.

## Shared controls and shell

### Brass action buttons

| Style | Source-backed appearance | Use |
| --- | --- | --- |
| `Widget.Alembic.Button` | Brass-light fill, deep-brass stroke `1.2dp`, ink label, serif bold, `10dp` radius, `2dp` elevation | Default positive action |
| `Widget.Alembic.Button.PrimaryCta` | Potion-teal fill, light-brass `1.4dp` stroke, pale label, `10dp` radius, `3dp` elevation | Primary action where the source already uses teal |
| `Widget.Alembic.Button.GoldCta` | Brass-light fill, rim-light `1.4dp` stroke, ink label, serif bold, `10dp` radius, `4dp` elevation | Gold primary action |
| `Widget.Alembic.Button.Secondary` | Parchment fill, brass stroke, ink label, `10dp` radius | Secondary action on light/neutral surfaces |
| `Widget.Alembic.Button.Console` | Deep surface, brass stroke and pale-brass label, `18dp` radius, `34dp` min height | Compact controls on dark console surfaces |

**Evidence:** `values/styles.xml`. Keep MaterialButton backgrounds in `backgroundTint`/style properties; the source explicitly warns against overriding MaterialButton with `android:background`.

### Search field and icon button

- Search field `bg_search_field`: theme-backed chip fill/stroke, `1dp` outline, `12dp` corners. Text and hint use the corresponding surface tokens.
- Header/search/sort actions use a `36dp` circular touch target, `8dp` icon padding, theme-backed fill/stroke and brass tint (`bg_icon_circle_dark`).
- `bg_emblem` is the larger branded badge; do not use it for every utility action.

**Evidence:** `bg_search_field.xml`, `bg_icon_circle_dark.xml`, `fragment_download_home.xml`, `activity_file_management.xml`.

### Status pill and file-type marker

- Status colors are mode-paired. Use the dark-ink `status_*` token on parchment and the `status_*_bright` token on dark panels.
- `bg_speed_pill` is a `20dp` status capsule using theme surface/outline attributes with a thin top highlight.
- File-type cards use the type-specific colors in `colors.xml`; `bg_file_type_badge` supplies an `11dp` white badge that is tinted by type in code.

**Evidence:** `TaskUi.kt`, `colors.xml`, `bg_speed_pill.xml`, `bg_file_type_badge.xml`, `DownloadAdapter.kt`, `FileAdapter.kt`.

### History archive surfaces

- `bg_history_frame` selects the parchment `bg_panel` in LIGHT and the Settings-style armored `bg_settings_panel` in DARK. Use it for the tab shell, summary, latest-speed card, history list and trend card.
- The archive toolbar keeps circular brass back/search actions at `38dp`; the search field has a leading magnifier and a `42dp` height. Downloads place date range beside search; speed history stacks date range below search.
- The summary frame is at least `122dp` high. Three equal metric columns use narrow vertical brass dividers and align near the top, leaving quiet space beneath.
- Download history uses a `40dp` brass file well, a bold filename, muted size/date metadata and a thin outlined status capsule. Month headers include the date/count, a small brass flourish, a rule and a collapse chevron.
- Speed history keeps the large latest result, three two-line metric columns, a centered timestamp, gauge-and-bars row icons, and a grid chart with teal points. The `查看详情` action opens the trend summary.

**Evidence:** `activity_ledger_history.xml`, `LedgerHistoryActivity.kt`, `bg_history_frame` aliases in `values/history_drawables.xml` and `values-night/history_drawables.xml`, `bg_history_file_well.xml`, `ic_speed_gauge.xml`, `SpeedChartView.kt`, and the two user-provided history prototypes.

### Parchment task card

**Visual standard:** Material card with warm parchment body, brass outline and a second inset brass line. The download row places a type potion at left, filename/priority/progress/meta in the center, and a wax-seal primary action at right. This composition is specific to a download task and should remain so.

**Exact values:** `Widget.Alembic.ParchmentCard` uses `6dp` radius, `1.5dp` stroke, `6dp` elevation and `8dp` max elevation. `fg_card_inset` adds a `1dp` brass line inset `4dp`. `item_download.xml` uses a `50dp × 64dp` `PotionBottleView`, `9dp` progress rail, and `48dp` primary seal button.

**Evidence:** `styles.xml`, `item_download.xml`, `fg_card_inset.xml`, `bg_parchment_surface.xml`, `PotionBottleView.kt`.

### Bottom navigation

**Visual standard:** persistent oak rail with a brass top seam, three balanced tabs, small centered icon and label, and a translucent brass selected pill. Host row is `54dp` high inside a `64dp` container, with `10dp` bottom padding; icon pill `52dp × 25dp`; icon `19dp`; label `10.5sp`.

**Mode behavior:** `bg_nav` is fixed dark oak in both themes. The selected/inactive tint changes in `DownloadActivity`; retain this as a shared shell anchor unless a future approved screenshot changes it.

**Evidence:** `activity_download.xml`, `DownloadActivity.kt`, `bg_nav.xml`, `bg_nav_top_line.xml`, `bg_nav_pill_active.xml`.

## Secondary page surfaces

### Detail telemetry well

`bg_metric_well` is a small dark recessed rectangle with a subtle green-brass edge. `Widget.Alembic.DarkCard` uses a dark surface, `16dp` corners, `5dp` elevation and `1dp` stroke. `bg_arcane_chamber` adds oak texture and colored arcane radial glows. These are dark detail components; they need light-mode counterparts if used over the parchment page.

### Add-download bottom sheet

The sheet layouts use `20dp` root padding, compact Material text fields and buttons. `ThemeOverlay.Alembic.BottomSheet` exists and sets a transparent modal surface, but no application/theme/class reference to this overlay was found. The final sheet backdrop is therefore not a stable component standard from the inspected source. Mark it **Confirm** before documenting a target skin.

**Evidence:** `sheet_add_download.xml`, `dialog_download_confirm.xml`, `ThemeOverlay.Alembic.BottomSheet` in `styles.xml`, `AddDownloadBottomSheet.kt`, `DownloadConfirmDialog.kt`.

