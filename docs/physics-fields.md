# Magnetic fields and timed pulses

In advanced body settings choose **Attract** or **Repel**, then enter acceleration in m/s² and range in document pixels. Stationary and moving bodies can emit. Receiving bodies can disable **Respond to magnetic fields**. Acceleration between mass centres is strength × (1 − distance/range)² inside the radius and zero at or beyond it. Coincident centres produce no force. Collision masks do not affect magnetism. Multiple emitters act in stable ID order.

Enable **Radial impulse** to send one outward motion pulse. Enter a project frame (fractions allowed), radius in pixels, total impulse in N·s and 1–2048 rays. At the first simulation substep at or after that frame, the source casts equally spaced rays from its current centre, beginning on the positive X axis. Each ray gives the nearest solid surface its share of the impulse, reduced linearly with distance. Static surfaces block pulses; sensors and collision-disabled fixtures do not. Misses transfer nothing. More rays refine sampling rather than multiplying the impulse. The source remains intact. Restart resets the one-shot; a source inactive at the scheduled time does not fire later.

Toggle either radius independently in the preview overlay strip. Magnetic parameter keyframes are covered by the shared property-animation milestone; pulse time is a scheduled event.
