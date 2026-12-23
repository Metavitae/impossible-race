package com.metavitae.impossiblerace
import android.opengl.*
import com.metavitae.impossiblerace.engine.*
import kotlin.math.*
val SX=2.0f
val W=1280; val HH=592
fun main(a: Array<String>) {
  val A="/home/metavitae/ImpossibleRace/app/src/main/assets"
  val pn=a[1].toInt(); val p=Cosmos.planet(pn); val track=Track.generate(p.seed, SX, 0.085f)
  val race=Race(track, Terrain.make(track,p)); race.addRivals(5,3,7L)
  val sc=Scene(track); val sky=Sky(track.sizeX, track.width); sky.sun=p.sun; sky.planet=p
  GLES20.glClearColor(0.035f,0.04f,0.12f,1f)
  sc.init(); sc.surfaces(android.graphics.Bitmap("$A/moon.jpg"),android.graphics.Bitmap("$A/rock.jpg"))
  val ks=listOf("ship","rival0","rival1","rival2","rival3","rival4"); sc.shipBodies(ks.associateWith{java.io.File("$A/ships/$it.mesh").readBytes()}, ks.associateWith{java.io.File("$A/ships/$it.txt").readText()}, ks.associateWith{android.graphics.Bitmap("$A/ships/$it.webp")})
  sky.init(android.graphics.Bitmap("$A/"+p.sun.texture())); sc.sunColor=p.sun.color
  newLook(sc)
  val inp=Race.Input(); var t=0f; val id=FloatArray(16); Matrix.setIdentityM(id,0)
  val view=FloatArray(16); val proj=FloatArray(16); val vp=FloatArray(16)
  val shots=a.drop(2).map{it.split(":")}
  for(s in shots.sortedBy{it[1].toFloat()}) {
    val until=s[1].toFloat()
    while(t<until){ race.step(1/60f, race.autopilot(inp)); t+=1/60f }
    GLES20.c("shot","\""+s[0]+"\"")
    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
    val q=track.pose(race.s,race.off); val fx=cos(q[3]); val fz=sin(q[3])
    when(s[2]) {
      "chase" -> { Matrix.setLookAtM(view,0,q[0]-fx*0.19f,q[1]+0.066f,q[2]-fz*0.19f,q[0]+fx*0.12f,q[1]+0.012f,q[2]+fz*0.12f,0f,1f,0f); Matrix.perspectiveM(proj,0,62f,W/HH.toFloat(),0.004f,60f) }
      "cockpit" -> { Matrix.setLookAtM(view,0,q[0]-fx*0.02f,q[1]+0.045f,q[2]-fz*0.02f,q[0]+fx,q[1]+0.045f-0.30f,q[2]+fz,0f,1f,0f); Matrix.perspectiveM(proj,0,70f,W/HH.toFloat(),0.002f,60f); sc.eye=floatArrayOf(q[0]-fx*0.02f,q[1]+0.045f,q[2]-fz*0.02f) }
      "side" -> { Matrix.setLookAtM(view,0,q[0]+fx*0.16f-fz*0.13f,q[1]+0.075f,q[2]+fz*0.16f+fx*0.13f,q[0]+fx*0.02f,q[1]+0.008f,q[2]+fz*0.02f,0f,1f,0f); Matrix.perspectiveM(proj,0,52f,W/HH.toFloat(),0.004f,60f) }
      "ships","shipsrear" -> { val r=s[2]=="shipsrear"; Matrix.setLookAtM(view,0,0f,0.21f,0.30f,0f,-0.004f,0.0f,0f,1f,0f); Matrix.perspectiveM(proj,0,36f,W/HH.toFloat(),0.004f,60f); Matrix.multiplyMM(vp,0,proj,0,view,0)
        GLES20.glClearColor(0.16f,0.20f,0.36f,1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT); GLES20.glClearColor(0.035f,0.04f,0.12f,1f)
        sc.drawSpace(id,view,vp,0f); GLES20.glClearColor(0.16f,0.20f,0.36f,1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        for(k in 0..5) sc.drawParked(id,vp,k-1,floatArrayOf(1f,1f,1f),(k%3-1)*0.125f,0f,(k/3)*0.115f-0.06f,if(r) 125f else -35f,1.25f,0f); continue }
      "a0","a1","a2","a3","a4","a5" -> { val k=s[2][1]-'0'; Matrix.setLookAtM(view,0,0f,0.075f,0.13f,0f,0.004f,0.0f,0f,1f,0f); Matrix.perspectiveM(proj,0,42f,W/HH.toFloat(),0.004f,60f); Matrix.multiplyMM(vp,0,proj,0,view,0)
        sc.drawSpace(id,view,vp,0f); GLES20.glClearColor(0.16f,0.20f,0.36f,1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT); GLES20.glClearColor(0.035f,0.04f,0.12f,1f)
        sc.drawParked(id,vp,k-1,floatArrayOf(1f,1f,1f),-0.05f,0f,0f,-35f,1.2f,0f); sc.drawParked(id,vp,k-1,floatArrayOf(1f,1f,1f),0.05f,0f,0f,75f,1.2f,0f); continue }
      "toys" -> { Matrix.setLookAtM(view,0,0f,0.05f,0.24f,0f,0f,0.0f,0f,1f,0f); Matrix.perspectiveM(proj,0,30f,W/HH.toFloat(),0.004f,60f); Matrix.multiplyMM(vp,0,proj,0,view,0)
        GLES20.glClearColor(0.16f,0.20f,0.36f,1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT); GLES20.glClearColor(0.035f,0.04f,0.12f,1f)
        val tn=Toon(); tn.init(); tn.aspect=W/HH.toFloat(); val g=FloatArray(4); val ball=Models.ball()
        val l=listOf(Toys.rocket(),Toys.shield(),Toys.warp(),Toys.tyre(),Toys.hourglass(),Toys.oilCan(),Toys.ice(),Toys.glue(),Toys.meteor(),Toys.oil())
        for((k,o) in l.withIndex()){ println("toy "+k+" "+o.triangles); val m=FloatArray(16); Matrix.setIdentityM(m,0); Matrix.translateM(m,0,(k%5-2)*0.052f,0.028f-(k/5)*0.056f,0f); val b=m.clone(); Matrix.rotateM(m,0,if(k==0) 25f else -28f,0f,1f,0f); if(k==0) Matrix.rotateM(m,0,40f,0f,0f,1f); Matrix.scaleM(m,0,1.25f,1.25f,1.25f); tn.toy(o,m,view,vp,g); if(k%2==0){Matrix.scaleM(b,0,2.35f,2.35f,2.35f); tn.bubble(ball,b,view,vp,g,Palette.item(Item.values()[k%9]),0.7f)} }; continue }
      "room" -> { val cx=track.sizeX/2; Matrix.setLookAtM(view,0,cx-0.55f,0.95f,track.width/2+1.25f,cx-0.05f,0.08f,track.width/2,0f,1f,0f); Matrix.perspectiveM(proj,0,46f,W/HH.toFloat(),0.01f,60f); Matrix.multiplyMM(vp,0,proj,0,view,0)
        GLES20.glClearColor(0.80f,0.76f,0.70f,1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT); GLES20.glClearColor(0.035f,0.04f,0.12f,1f)
        sc.sun=0.6f; sc.draw(id,view,vp,race,t,1f,beacon=true); sc.sun=0f; println("room triangles "+sc.trianglesDrawn); continue }
      else -> { val cx=track.sizeX/2; Matrix.setLookAtM(view,0,cx,1.5f,track.width/2+1.9f,cx,0.1f,track.width/2,0f,1f,0f); Matrix.perspectiveM(proj,0,52f,W/HH.toFloat(),0.01f,60f) }
    }
    Matrix.multiplyMM(vp,0,proj,0,view,0)
    sc.drawStars(vp); sc.drawGround(id,view,vp); sky.draw(id,view,vp,t)
    sc.draw(id,view,vp,race,t,1f,hidePlayer=s[2]=="cockpit",beacon=s[2]=="board",chase=s[2]=="chase"); sc.eye=null
    println(s[0]+" triangles "+sc.trianglesDrawn+" s="+race.s+" v="+race.v)
  }
  GLES20.save(a[0])
}
