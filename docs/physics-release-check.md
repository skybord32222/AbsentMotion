# Try Physics on a disposable project

Import [drop-and-bake.xml](../testdata/physics/drop-and-bake.xml) into the Compat test app as an ordinary project XML. Save the file rather than a GitHub HTML page. It is a self-contained 400×400, three-second, 30 fps composition: no downloaded assets or production project needed.

1. Open the project at frame 0. On Android open **+ → Tools → Physics**. On desktop open **Tools → Physics** in the left library. No layer selection is needed. The three layers start Off. Tap the Ball and Box mode buttons once for Dynamic. Tap Floor twice for Static. Do not enable the bottom world wall: the Floor layer itself is the obstacle.
2. Play or scrub. The ball and box should move downward, collide with the floor and stay above it. Jump back to the start and scrub again: the same frame should give the same pose. Moving off-stage must not paint over the controls.
3. In Bake options leave **Copy** on and apply. The copy should open with ordinary editable position/rotation keys; scrub outside Physics. Reopen the original: the ball and box should still have no generated keys. For in-place testing, use only the disposable original: turn Copy off, apply, undo once and redo. Cancel or discard an uncommitted edit and confirm that no layers changed.
4. In Physics on the disposable copy, select Ball and open **Keys & batch**. Set a Density key at frame 6 to 2.5, choose save settings, close and reopen. Confirm the same property, frame and value. Record APK tag, device/OS, whether both Apply modes worked, and the first unexpected step. A host test, successful build or earlier preview result does not establish that this device passed.

Cancel during a running bake stops that operation and keeps the working settings; use Cancel again and Discard only to leave without saving. In-place Apply writes and syncs a staged project file before replacing the original and adding a single undo entry. A save failure leaves the open project and its history unchanged so you can retry. The Driven anchor defaults to the collider’s centre of mass; a saved explicit anchor, including an old explicitly stored zero, remains body-local.

## Acceptance evidence and outstanding scope

| Spec cases | Automated evidence in this checkout | What that does not establish |
|---|---|---|
| T01–T05 mechanics, filters, events, timing | Imported XML → solver → serialized native tracks evaluated at every frame; PhysicsSimulation, Settings, Trigger, Persistence tests (including one-frame obstacles, stacking and fast contact). | Phone touch and playback performance. |
| T06–T09 kinematic, dormant, driven, triggered | PhysicsModes and PhysicsTrigger regressions exercise handoff, wake, deflection and trigger restart policies. | Every combination of authored source curves. |
| T10–T11 geometry and frozen shapes | Geometry and ColliderAdapter tests cover holes, compound groups, glyph outlines, malformed fallback and parent transforms. | Every device's font outline or an animated collider that continually changes shape; geometry is intentionally frozen at activation. |
| T12–T15 fields, water, portals | PhysicsFields, Fluid and Portal tests cover cutoffs, shielding, overlaps, submerged area, signed velocity and true re-entry; PhysicsBake checks the jump at subframe times. | An exact fluid simulation or pixel-perfect overlay across device renderers. |
| T16–T19 animation, transforms, preview, batch | PhysicsAnimation, ColliderAdapter, WorkspaceSession, Canvas and KeysUi tests exercise keyed settings, coordinate mapping, replay, pixel clipping, seeded batches and actual property entry. | Complete exploratory touch/accessibility testing or every numeric setting individually. |
| T20–T24 bake, preservation, apply and persistence | Bake, Copy and Persistence tests cover dense/optimized output, native keys, undo/redo, copied media, file isolation, failure cleanup, saved source and cropped rebakes. | Full video export on both platforms for this revision. |
| T25–T28 lifecycle, recovery, compatibility and repeatability | Persistence, Copy, Settings, Portal and Bake regressions cover rename/removal/new ID, corrupt metadata, stale source, cancellation, older input, fixed replay and native holds. | Every regroup/duplicate sequence or every older application version. |
| T29 workloads | Instrumented host JVM results below; cancellation during dense activation also has a regression. | Android heap/thermal/UI limits and worst-case all-pairs dynamics. |
| T30 platforms | Desktop JVM tests include real Compose mouse/touch event dispatch and a pixel assertion; the manual flow above targets the real editors. | A packaged desktop smoke test or an Android hands-on pass on this exact revision. Do not mark V1 accepted on these figures alone. |

Design choices and force/geometry conventions: [materials and clock](PHYSICS.md), [colliders](physics-colliders.md), [body modes](physics-body-modes.md), [events](physics-trigger-and-contacts.md), [fields](physics-fields.md), [water](physics-waterlike.md), [portals](physics-portals.md), [keys and presets](physics-animation-and-presets.md).

## Reproducing the host profile

On a desktop-development checkout with its Gradle prerequisites and JDK 21 on PATH, run `bash tools/physics-profile/run.sh`. This also reimports the Android fixture, bakes it, reparses its XML, compares all moving-layer Y coordinates to preview and verifies the original input and floor were not changed.

One Linux x86_64 host run (Xeon Platinum 8573C, Zulu 21; two substeps/frame). Gridded non-overlapping falling boxes or concave L-shaped, two-fixture compounds. Timing is wall clock, a single sequential JVM run including warmup, not a throughput guarantee. Physics sampling and optimized bake exclude import, UI, native rendering and disk persistence. Cache size is the measured reachable graph of the collected frame-to-pose maps using JVM instrumentation, objects counted once; includes shared boxed IDs if reachable, excludes solver, project and UI. This is not total JVM heap or Android retained size.

| Bodies | fps × frames | Fixtures | Cached poses | Cache bytes | Sim ms | Bake ms | Editable keys |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | 24 × 48 | 1 | 48 | 10264 | 32 | 21 | 43 |
| 50 | 30 × 60 | 50 | 3000 | 279088 | 70 | 106 | 2550 |
| 51 | 60 × 120 | 102 | 6120 | 566616 | 147 | 91 | 3519 |
| 200 | 30 × 60 | 200 | 12000 | 1094848 | 148 | 132 | 10200 |
| 201 | 24 × 48 | 402 | 9648 | 880984 | 221 | 107 | 8643 |
| 500 | 30 × 60 | 500 | 30000 | 2664928 | 509 | 355 | 25500 |
| 501 | 30 × 60 | 501 | 30060 | 2669752 | 329 | 188 | 25551 |
| 5 | 60 × 1800 | 10 | 9000 | 994632 | 49 | 46 | 5935 |

The preview warns above 500 bodies and rejects ranges exceeding **500,000 frames plus active pose entries**. More than **100,000** simultaneous logical contact pairs or **500,000** contact transitions abort the preview rather than discarding setup. Dense overlap and many detailed fixtures can be much slower than this grid. Shorten the range, reduce active bodies or use simpler colliders when a limit is hit. Measure a representative Android device before setting any phone-specific budget.
