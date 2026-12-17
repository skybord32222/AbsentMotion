# Physics

Start with the [current Android and desktop walkthrough, measurements and verification limits](physics-release-check.md). These notes below describe the original milestones; the current default is to **apply to a copy**.

## First drop and bake (original milestone)

Open a composition, put the playhead where simulation should start and open **Tools → Physics**. For a ready-made test scene, import [drop-and-bake.xml](../testdata/physics/drop-and-bake.xml), which has a ball, a tilted box and a floor. Each row starts Off. Tap a row’s setting to cycle through Dynamic, Static and Off: use Static for the floor. Play or scrub to see the collision shapes. Apply writes standard editable position and rotation keys into the current composition; Cancel writes nothing. One editor Undo restores the previous animation. Physics never runs during ordinary timeline playback or export.

**Set a custom simulation range:** Open **Bake options** (the sliders button on mobile), then enter **Start** and **End** as inclusive whole-frame numbers. The playhead and the composition end only provide the initial values. For example, you can preview frames **80–130** on a project that currently ends at frame 100. The editor timeline begins at frame 0, and very large ranges or body counts are rejected to keep the preview responsive.

By default, each body is active only during its layer’s existing clip, so frames outside that clip do not generate keys. To bake for longer, turn on **Extend enabled clips to range**. This previews the longer eligible clips and only applies their new timing when you bake. Native keys retain their project times, and clips that aren’t enabled are not extended. Timing-locked clips, groups, and video-filled clips keep their own trims. Saving the Physics setup without baking does not resize any layer.

This first slice accepts visible, unlocked, unparented rectangles and uniformly scaled circles with constant geometry and transforms. Tilt, skew and linked transform/size values are not supported in this slice. An unavailable layer remains in the original scene. Layers keep their existing in/out timing. Pivots and signed scales are interpreted at activation. Basic visual styling and the location Z coordinate survive. When a layer already has authored transform keys, this initial workspace deliberately refuses to overwrite them. Richer geometry, hierarchy, persistent source capture and the default safe duplicate destination are subsequent milestones; the in-place action in this slice is not the default for the completed feature.

The shared solver is dyn4j 5.0.2 (BSD-3-Clause). Positions and dimensions at the editor boundary are composition pixels, Y increases downward, and angles are clockwise degrees like the raw XML rotation track. Internally 100 pixels = 1 metre. Gravity is 9.81 m/s² downward; two fixed updates per project frame are independent of screen refresh. Each collision fixture has density 1, friction 0.5 and restitution 0.3. Bodies are inserted in stable ID order. The initial frame shows the source pose; a layer begins at its first displayed composition frame and remains through its last. Preview and bake use the same absolute-frame sample data. Normal native keyframe interpolation, rather than a live solver, provides editor playback.

This first preview caches one immutable pose map per frame. It conservatively declines ranges exceeding 500,000 combined frames and active body samples rather than risking an Android out-of-memory crash. Move the playhead closer to the end or select fewer bodies to shorten a preview. This is a temporary cache memory safeguard, not a solver limit or a claim about final scene-size targets.

The focused tests are shared by Android and desktop. They verify motion, contact against a static floor, trim timing and repeatability, and compare actual native location tracks at each displayed frame before checking unaffected layers, Z, styling and undo/redo. To run them on a configured checkout:

    ./gradlew -p pc test --tests '*PhysicsSimulationTest' --tests '*PhysicsBakeTest'
    ./gradlew :app:testFossDebugUnitTest --tests '*PhysicsSimulationTest' --tests '*PhysicsBakeTest'

A passing host-only solver test is not a substitute for checking the real editors on Android and desktop.

## Body and World controls

Use **Settings** next to an enabled layer to edit its physical material, initial motion, drag, signed gravity multiplier, collision group and mask. Positive launch direction and spin are clockwise on screen; speed is metres per physical second. Solid bodies respond to each other only if both masks permit the pair. A sensor reports contact without blocking, and Disabled removes that body's contact and collision response without disabling its gravity or velocity. Dead, unlike a Disabled moving body, leaves both simulation and baking entirely. Cycling participation Off and back on retains the settings for this session. Configuration is session-local until the persistence milestone.

**World** changes gravity, physical scale, the substeps per composition frame (1–16), the physical time divisor (0.01–100), solver quality (1–32 velocity iterations), continuous detection and each boundary wall independently. A divisor of 2 gives half-speed physical motion. Walls apply only to solid bodies, even when body-to-body response or all group bits are off; sensors do not become floor tiles. Contact begin/end transitions are deduplicated per pair, including substeps; the frame readout displays how many contact transitions occurred on the selected frame. This is preview information, not persisted contact output. The inspector rejects invalid values before Apply. Cancel discards its draft; Apply recomputes the preview but does not write the main timeline.

Activation contacts query the solver broadphase before exact overlap testing. Expensive scans check cancellation periodically. Above 500 bodies there is an explicit workload warning; a single contact set over 100,000 logical pairs stops the preview without discarding the settings. These are preview resource limits, not claims of measured device performance.
