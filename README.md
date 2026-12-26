# Interior Site Notes (Android)

Requirement-gathering app for interior designers on client site visits. Everything is stored on the phone (works offline).

- **Projects** (e.g. "Ram Sir's Flat – Sayuk") with flat owner name, contact number, email, location name and notes.
- **Map location** per project: "I'm here" (GPS on site), pick in Google Maps and *Share → Interior Site Notes*, or paste
  a maps link (short `maps.app.goo.gl` links are expanded). "Open map" later opens it in any maps app.
- **Rooms / folders** inside a project: MBR, CBR, Guest Bedroom, Kitchen, Living Room… or a custom name.
- **Items** inside a room (auto-named Wall A, Wall B…), captured from the camera, the gallery or a blank sketch sheet.
- **Sketch tools**
  - *Draw*: draw roughly with a finger; corners are detected and near-horizontal/vertical lines are straightened.
  - *Corners*: tap each corner; tap the green first point to close the shape.
  - *Box*: drag a rectangle (windows, doors, niches inside a wall).
  - *Size line*: offset dimensions such as window top to ceiling; ends snap to corners and wall lines.
  - *Text* and *Pen* for notes and free marks on photos.
  - *Select*: tap any line to enter its size; drag corners (right angles are kept); label shapes (Window, Wardrobe…).
  - All tools work on top of photos. *Fade photo* lightens the picture so lines stand out; turn off
    *Auto-straighten* to follow walls photographed at an angle.
- **Sizes**: value plus a unit dropdown (mm, cm, m, inch, feet, feet+inch). Fractions like 2½ or 2 1/2 work. Sizes are
  also stored as millimetres for future 2D/3D generation.
  - Adjust any shape by dragging its round corner handles in any tool, no need to undo and redraw.
- **My business** (shop icon on the Projects screen): studio name, designer name, phone, email, website, address and logo.
  These are printed as a letterhead and footer on every PDF page and shared image.
- **Measured by**: each project records who took the measurements; it appears on the PDF cover and on every page.
- **PDF export**: share a whole project or one room (cover page + one page per item with its sketch and size list).
- **Share as image**: the share icon in the sketch editor sends that item as a branded A4 JPEG (good for WhatsApp).
- **Markers** tool: switchboard, AC, plumbing, beam, column and light points with offset notes.
- **Auto sq.ft**: labelled 4-sided shapes with width and height show their area.
- **Voice notes**: mic button on item notes and room requirements (Android speech-to-text).
- **Client requirements per room**: tags (wardrobe, loft, TV unit…), material, budget, notes, plus reference photos.
- **Site readiness checklist** and **client sign-off** (finger signature) per project; both print on the PDF summary page.
- **Rough estimate**: rate card per sq.ft (Estimate card → Edit rates); labelled shapes are priced automatically.
- **Send summary**: formatted text for WhatsApp with rooms, sizes, markers, checklist and estimate.
- **To scale + CAD export**: "To scale" redraws a shape from its typed sizes; export DXF (AutoCAD) or SVG in mm.

## Getting the APK

No local Android tools are needed. Every push to `main` runs **.github/workflows/build-apk.yml** on GitHub Actions,
which runs the unit tests and builds the debug APK. Open the repo's **Actions** tab → latest run → download the
`InteriorSiteNotes-debug-apk` artifact, unzip it and install `app-debug.apk` on the phone (allow "install unknown apps").

## Code map

- `sketch/Model.kt` – drawing model (shapes, size lines, text, pen), units and size parsing.
- `sketch/Geometry.kt` – straightening, freehand corner detection, snapping, hit tests.
- `sketch/SketchRenderer.kt` – single renderer used by the editor, thumbnails and PDF.
- `ui/editor/` – sketch editor screen, tools, gestures (one finger draws, two fingers zoom/pan), size dialog.
- `data/` – Room database: projects → areas (rooms) → requirements (items).
- `util/PdfExporter.kt`, `util/PhotoStore.kt` – PDF export/share and photo import.
