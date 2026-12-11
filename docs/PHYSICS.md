# Physics: first drop and bake

Open a composition, put the playhead where simulation should start and open **Tools → Physics**. For a ready-made test scene, import [drop-and-bake.xml](../testdata/physics/drop-and-bake.xml), which has a ball, a tilted box and a floor. Each row starts Off. Tap a row’s setting to cycle through Dynamic, Static and Off: use Static for the floor. Play or scrub to see the collision shapes. Apply writes standard editable position and rotation keys into the current composition; Cancel writes nothing. One editor Undo restores the previous animation. Physics never runs during ordinary timeline playback or export.

This first slice accepts visible, unlocked, unparented rectangles and uniformly scaled circles with constant geometry and transforms. Tilt, skew and linked transform/size values are not supported in this slice. An unavailable layer remains in the original scene. Layers keep their existing in/out timing. Pivots and signed scales are interpreted at activation. Basic visual styling and the location Z coordinate survive. When a layer already has authored transform keys, this initial workspace deliberately refuses to overwrite them. Richer geometry, hierarchy, persistent source capture and the default safe duplicate destination are subsequent milestones; the in-place action in this slice is not the default for the completed feature.

The shared solver is dyn4j 5.0.2 (BSD-3-Clause). Positions and dimensions at the editor boundary are composition pixels, Y increases downward, and angles are clockwise degrees like the raw XML rotation track. Internally 100 pixels = 1 metre. Gravity is 9.81 m/s² downward; two fixed updates per project frame are independent of screen refresh. Each collision fixture has density 1, friction 0.5 and restitution 0.3. Bodies are inserted in stable ID order. The initial frame shows the source pose; a layer begins at its first displayed composition frame and remains through its last. Preview and bake use the same absolute-frame sample data. Normal native keyframe interpolation, rather than a live solver, provides editor playback.

This first preview caches one immutable pose map per frame. It conservatively declines ranges exceeding 500,000 combined frames and active body samples rather than risking an Android out-of-memory crash. Move the playhead closer to the end or select fewer bodies to shorten a preview. This is a temporary cache memory safeguard, not a solver limit or a claim about final scene-size targets.

The focused tests are shared by Android and desktop. They verify motion, contact against a static floor, trim timing and repeatability, and compare actual native location tracks at each displayed frame before checking unaffected layers, Z, styling and undo/redo. To run them on a configured checkout:

    ./gradlew -p pc test --tests '*PhysicsSimulationTest' --tests '*PhysicsBakeTest'
    ./gradlew :app:testFossDebugUnitTest --tests '*PhysicsSimulationTest' --tests '*PhysicsBakeTest'

A passing host-only solver test is not a substitute for checking the real editors on Android and desktop.
