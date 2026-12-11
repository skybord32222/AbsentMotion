# Physics collider generation

The solver uses scene pixels at the layer's first active frame. Geometry is generated off the editor thread, scaled into metres only at the solver boundary and held fixed while the visual artwork can continue animating.

**Detailed** keeps analytic boxes and true circles. Ellipses, stars, polygons, path contours, supported glyph outlines, drawings and visible group children use non-overlapping convex fixtures. Hole contours subtract area and overlapping filled contours contribute mass only once. Mesh lines show fixture boundaries; the centre marker is area-weighted. A basic text rectangle is a fallback, not an exact glyph outline. A nested group is evaluated at its own local time, with its composition centre as origin.

Arrow, teardrop and multifoil presets use the native artwork outline at activation, including their shape properties and rounded corners. A missing outline falls back to a flagged approximation; custom edited paths retain their authored contours.

To compare preview with ordinary playback, import [preset-outline-check.xml](../testdata/physics/preset-outline-check.xml), enable the three shapes as Dynamic and the floor as Static. At frame 0, Detailed should show a narrow arrow shaft, pointed drop and five flower lobes, not three squares. Scrub to impact, note the frame, Apply to a copy, then compare in composition coordinates at that same frame with the layer deselected.

Precision levels 1–4 use a 2 / level pixel deviation bound for cubic curve flattening (default 2: 1 px), at most 10 subdivisions deep. Ellipses use 12 × level contour vertices. Detailed decomposition is capped at 128 × level input vertices and fixtures. If a contour crosses itself, exceeds the budget, or cannot be flattened consistently, the tool uses a flagged hull or bounds instead. In **Convex hull** mode, hulls with more than 64 corners fall back to a box. **Bounds** intentionally treats the entire extent as solid, including cutouts. Invalid zero-area or nonfinite shapes are unavailable; nulls, audio, cameras, lights and models are not collision bodies.

Baking converts the simulated world pose back to native parent-relative editable keys using the parent's pose at each frame, including simulated parents. Locked layers and noninvertible, reflected/nonuniform parent scales, or unsupported tilted/skewed hierarchies are not written. Artwork scale, Z and unrelated layer properties stay in the project.
