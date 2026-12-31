# App UI Design System

## Visual authority

The paired **File Management** screenshots supplied by the user are the app-wide visual reference:

- **Light mode:** warm parchment, brown ink and restrained brass ornament.
- **Dark mode:** deep oak, warm brass hardware and parchment-colored text.

The screenshots show File Management in multi-selection mode. Their colors, materials, borders, icon treatment and selection contrast are global references; their file list and bottom action layout are specific to File Management. Other pages keep their own business layout and adopt the matching mode's visual language.

The supplied light/dark bottom-navigation prototype is the reference for the app shell's navigation rail: a parchment or oak plank, brass hardware and three evenly styled Download, ledger and Settings actions. The active route highlights its icon without adding a selected tile. Its composition applies to the shared bottom navigation only.

Use the screenshots for visual relationships and the Android resources for implementation values. Image dimensions are not dp measurements because device density and scaling are unknown. Where a screenshot detail has no source equivalent, describe its appearance and mark its exact color, size or effect **Confirm**. Do not turn a visual estimate into a token.

The earlier Settings screenshot remains evidence for the dark Settings controls. It does not override the paired File Management references for the app-wide light/dark contract.

## App-wide visual language

The app looks like an old workshop archive built from two materials: parchment in light mode and oak in dark mode. Brass acts as the shared frame and hardware. Serif headings and compact metadata give the interface an archival character. Corner engraving, bevels, inset lines, medallions and rivets provide depth.

Use those materials consistently across the whole screen. A light screen should not keep large dark-only panels with pale text; a dark screen should not leave primary cards as bright parchment unless a specific reference approves that contrast.

## Mode standards

| Element | Light mode reference | Dark mode reference | Shared rule |
| --- | --- | --- | --- |
| Page field | Cream parchment with faint paper fibers, irregular aged edges and warm variation | Deep brown oak with visible horizontal grain and soft warm light | Texture stays low contrast behind content |
| Main card | Pale parchment face, antique brass frame, inner hairline and delicate engraved corners | Dark oak face, layered brass rim, carved corners and restrained edge light | Preserve a clear face, frame and inset relationship |
| Primary text | Dark umber/ink | Parchment cream | Strong contrast against the active surface |
| Supporting text | Muted warm brown | Muted tan/parchment | Smaller and quieter than the primary line |
| Brass | Darker brass for readable text; pale gold for highlights and selected controls | Pale gold/brass for outlines, icons and emphasis | Use brass for structure and emphasis, not every line of text |
| Selection | Brightened parchment card, warm brass edge and a distinct wax-seal check | Oak card with a luminous brass edge, small teal corner glints and a wax-seal check | Selected state must read from both the frame and selection mark |
| File identity | Compass-like brass medallion with a document, film or vial symbol | Same medallion silhouette over dark oak, with brighter metal and restrained liquid-color accents | Keep the file-type symbol legible and recognizable |
| Destructive action | Red ink/seal accent on parchment | Deep red surface or seal accent against oak | Reserve red for destructive or failure states |

The screenshots establish these appearances, not exact hex values. In particular, do not sample screenshot pixels and call them app tokens without a source value and known image scaling.

## Existing source tokens

These values are source-backed in app/src/main/res/values/colors.xml and the theme files. They provide the current implementation palette; they are not claims that every screenshot pixel equals the token.

| Role | Existing token | Value | Mode use |
| --- | --- | --- | --- |
| Parchment | alchemy_parchment | #F1E4CA | Light card face |
| Raised parchment | alchemy_parchment_light | #F5E9D0 | Light raised surface and controls |
| Parchment page base | alchemy_parchment_dark | #DFCAA2 | Light theme background token |
| Cream | alchemy_parchment_cream | #FFF8EA | Light highlight and pale icon/text |
| Ink | alchemy_ink | #2B1E16 | Primary text on parchment |
| Muted ink | alchemy_ink_muted | #6E5A49 | Supporting text on parchment |
| Brass | alchemy_brass | #B68B4C | General metal outline |
| Brass highlight | alchemy_brass_light | #E4C27D | Highlighted metal and filled controls |
| Dark-surface brass text | alchemy_brass_pale | #E2BE79 | Emphasis on oak surfaces |
| Deep brass | alchemy_brass_dark | #694B20 | Ink-like metal on parchment |
| Dark page text | alchemy_text | #F5E9D3 | Primary text on oak |
| Dark title text | alchemy_text_title | #F3E1BD | Headings and prominent values on oak |
| Dark secondary text | alchemy_text_muted | #B99E7C | Metadata on oak |
| Potion teal | alchemy_potion | #2EC4B6 | Restrained active/flow accent |
| Light error | alchemy_seal | #B23A32 | Destructive/error emphasis on parchment |
| Dark error | alchemy_seal_bright | #E06C62 | Destructive/error emphasis on oak |

Status colors are paired: status_* is intended for parchment, while status_*_bright is intended for dark surfaces. File-type color tokens exist in colors.xml, but the screenshot's exact medallion tint and selected glow are **Confirm**.

## Background and surface evidence

### Light

- drawable/bg_page.xml uses a vertical gradient from #EFE2C6 through #E6D3AE to #DBC295, parchment texture at alpha 0.30, and a warm radial highlight.
- Settings' light panel uses parchment fiber at alpha 0.28 plus a low-contrast warm wash; theme cards use 0.29 unselected and 0.24 selected parchment overlays to preserve the frosted paper finish across states.
- bg_parchment_surface.xml is a stretchable parchment panel image.
- Widget.Alembic.ParchmentCard currently supplies a 6dp radius, 1.5dp brass stroke, 6dp elevation and 8dp maximum elevation.
- The File Management screenshot adds decorative corners and a visibly aged paper face. Exact image-to-layout scaling and screenshot shadow strength are **Confirm**.

### Dark

- drawable-night/bg_page.xml uses theme surface/background values, oak texture at alpha 0.38, warm radial light and a bottom vignette.
- bg_archive_card keeps the download and file archive card dimensions paired across modes; DARK uses the oak face and restrained texture from drawable-night/bg_archive_card_unselected.xml, with a brighter selected face from bg_archive_card_selected.xml.
- Night theme source values include alchemy_bg #1E1815, alchemy_bg_deep #130E0C, and #2A211C for colorSurfaceContainerHigh.
- bg_settings_panel_dark.xml is the source-backed dark forged surface: #34271B → #281D15 → #1B130F, 1.5dp brass stroke, 4dp corners, oak texture at alpha 0.16, 0.7dp inset line and 28dp corner armor.
- Settings resolves its background and panel through settings_drawables.xml and values-night/settings_drawables.xml. LIGHT uses bg_page and bg_settings_panel_light; DARK uses the oak page and bg_settings_panel_dark. The File Management reference remains the app-wide style benchmark.
- Those Settings panel dimensions describe that drawable only. The exact glow strength outside the observed selection treatment is **Confirm**.

## Typography

| Role | Source evidence | Standard |
| --- | --- | --- |
| Page/selection title | TextAppearance.Alembic.PageTitle; File Management overrides it to 17sp | Bold serif, mode-aware title color |
| Card/file name | TextAppearance.Alembic.CardTitle | Bold serif, 15sp, ink on parchment |
| Card metadata | TextAppearance.Alembic.CardMeta | 11sp, muted ink |
| Filter labels | Widget.Alembic.BookmarkTab | 12sp bold; compact and centered |
| Bottom action labels | File Management layout | 10.5sp bold under an 18dp icon |

The project uses the generic Android serif family; no bundled display font was found. The screenshot's exact face is therefore **Confirm**.

## Spacing, borders and depth

- File Management source uses 16dp horizontal page margins for search and file cards, 8dp above category chips, 6dp chip spacing, and 5dp vertical file-card margins.
- Its search control is 40dp high; bookmark chips have a 30dp minimum height, 9dp corner radius and 11dp horizontal text padding.
- File cards currently use a 42dp type badge and 12dp gap to the text block. Those are source dimensions; the screenshot's medallion has a different ornamental silhouette.
- Light paper edges are soft and aged. Dark oak panels use more visible brass layering and corner hardware. Do not apply one radius or one border weight to every component.
- Screenshot-only corner curls, glow, bevel depth and exact shadow are **Confirm** until a drawable or view property defines them.

## Icon and selection language

- Utility actions use circular brass-rimmed buttons (bg_icon_circle_dark, 36dp in File Management, 8dp icon padding).
- File types use a compass-medallion language in the approved screenshots. Existing item_file.xml currently uses a 42dp tinted rounded-square badge; this is a documented gap from the visual reference.
- The selected file state pairs a visible selection mark with a highlighted card. FileAdapter.kt uses the wax-seal selector and a 2.5dp selected frame, brass on parchment and teal on oak. Preserve the screenshot relationship when revising the component; exact glow colors are **Confirm**.
- Icons should match their action or file type. Keep teal limited to active/flow details and red to destructive/failure states.

## Global rules and page-specific composition

**Global:** mode palettes; parchment-versus-oak surfaces; brass framing; serif title hierarchy; muted metadata; medallion and engraved icon language; paired status colors; visible selected/destructive states.

**Page-specific:** File Management's search/category/file-list structure and 2×3 selection actions; Settings' section/control arrangement; Download's task progress layout; ledger's statistics/history structure; detail pages' telemetry hierarchy.

Reuse materials and component rules. Do not copy the File Management list, Settings controls or selection toolbar into unrelated screens.

## Items to confirm from an implementation screenshot

- Exact screenshot density and any crop/scale applied to the two supplied images.
- The selected card's exact glow strength and small teal corner accents.
- Whether file medallion hues follow existing file_type_* tokens or use a more uniform brass treatment.
- Exact screenshot-to-layout scale, ornamental contours and glow strength for the supplied light/dark bottom-navigation prototype.
- Whether modal/dialog surfaces should switch to oak in dark mode. Current alert dialog theme uses parchment in both modes.
