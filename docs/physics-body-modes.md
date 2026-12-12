# Physics body modes

Open a composition, choose **Tools → Physics** in the desktop left library or **+ → Tools → Physics** on Android, select a body, and open its settings. These settings affect the physics preview. Applying the result creates ordinary, editable position and rotation keys. Previewing does not modify the project.

- **Dynamic** responds to gravity, launch velocity, materials and collisions immediately.
- **Kinematic** follows the authored animation (including its parent transform). A moving kinematic body can push dynamic bodies without being pushed back. Choose **Never** to keep following the track, **Frame** for an explicit release, or **Last key** to release at the latest position or rotation key in the layer’s parent chain. On release the body inherits linear and angular velocity measured over one simulation substep. If the configured release was before the body's first visible frame, it starts dynamic immediately.
- **Dormant** waits either fixed in place or dynamic without gravity. The first eligible solid contact wakes it; passing through a sensor does not. Restarting a preview resets the dormant state.
- **Driven** uses a spring rather than overwriting the body’s pose. The anchor chases its authored position; ordinary contacts can deflect it. Tension controls how hard it follows, and damping controls oscillation. Choose **Anchor** in the preview to drag the attachment point, or enter its local X/Y coordinates in pixels. The spring and torque are bounded for numerical stability.

Stage boundaries are optional. A falling body can leave the stage when there is no bottom wall.
