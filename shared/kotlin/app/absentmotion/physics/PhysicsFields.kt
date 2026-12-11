package app.absentmotion.physics

internal enum class Magnet { Off, Attract, Repel }
internal data class FieldSettings(val magnet:Magnet=Magnet.Off,val strength:Double=5.0,val reach:Double=200.0,val accept:Boolean=true,
    val pulse:Boolean=false,val pulseFrame:Double=0.0,val pulseReach:Double=200.0,val impulse:Double=1.0,val rays:Int=128) {
    init {
        require(strength.isFinite() && strength in 0.0..1000.0 && reach.isFinite() && reach in 0.0..1e7)
        require(pulseFrame.isFinite() && pulseFrame in 0.0..Int.MAX_VALUE.toDouble() && pulseReach.isFinite() && pulseReach in 0.0..1e7)
        require(impulse.isFinite() && impulse in 0.0..10000.0 && rays in 1..2048)
    }
}
