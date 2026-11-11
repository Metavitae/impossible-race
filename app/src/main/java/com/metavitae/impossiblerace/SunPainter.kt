package com.metavitae.impossiblerace

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Six Suns, each its own body (founder, Nov 11: "not just in colours but in sizes and shapes, and the skin in a
 * different pattern"). One square facing the camera per Sun, one shader; `kind` = the Sun's index picks its body:
 *  0 Auren  - medium, round, calm: the real NOAA picture (the "true" Sun)
 *  1 Cobre  - a bit larger, squashed flat by a fast spin, streamers off its sides; skin: bands swept round by the spin
 *  2 Brasa  - a huge red giant with a soft breathing edge; skin: giant boiling cells with glowing cracks (lava)
 *  3 Cian   - tiny, hard and bright with sharp star spikes; skin: crystal facets that sparkle as it turns
 *  4 Albor  - a twin pair orbiting each other; skin: spiral storms
 *  5 Umbra  - large, a tilted dust ring, a dark moon crossing now and then; skin: dark spots, an ageing Sun
 * The skins are made in the shader, so they move. Shared by the race sky, the home Sun card and the opening.
 */
class SunPainter {
    companion object {
        /** Body size against the reference Sun (Auren = 1). Albor's is each twin's. */
        val SIZE = floatArrayOf(1.00f, 1.15f, 2.00f, 0.42f, 0.62f, 1.35f)
        /** How far each Sun's look reaches (corona, streamers, spikes, ring), in reference radii: for fitting it on screen. */
        val REACH = floatArrayOf(1.5f, 2.2f, 2.9f, 1.3f, 1.6f, 3.0f)
        private const val E = 2.6f   // the square's half size, in body radii
    }
    private var prog = 0
    private lateinit var quad: FloatBuffer
    private var uP = -1; private var uC = -1; private var uH = -1; private var uK = -1; private var uT = -1; private var uE = -1
    private var uA = -1; private var uSc = -1; private var uS = -1; private var uSeed = -1; private var aQ = -1

    /** Call when the drawing context is (re)made. */
    fun init() {
        prog = Gl.program(
            "uniform mat4 P; uniform vec3 C; uniform float H; attribute vec2 q; varying vec2 v; void main(){ v=q; gl_Position=P*vec4(C+vec3(q*H,0.0),1.0); }",
            FS)
        quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }
        uP = GLES20.glGetUniformLocation(prog, "P"); uC = GLES20.glGetUniformLocation(prog, "C"); uH = GLES20.glGetUniformLocation(prog, "H")
        uK = GLES20.glGetUniformLocation(prog, "k"); uT = GLES20.glGetUniformLocation(prog, "t"); uE = GLES20.glGetUniformLocation(prog, "e")
        uA = GLES20.glGetUniformLocation(prog, "a"); uSc = GLES20.glGetUniformLocation(prog, "sc"); uS = GLES20.glGetUniformLocation(prog, "s")
        uSeed = GLES20.glGetUniformLocation(prog, "seed"); aQ = GLES20.glGetAttribLocation(prog, "q")
    }

    /**
     * Draw Sun `kind` centred at (cx, cy, cz) in eye space; `r` = the reference radius (Auren's) there.
     * Additive blending (black = see-through); depth test off. `tex` = Auren's NOAA picture (others don't use it).
     */
    fun draw(proj: FloatArray, cx: Float, cy: Float, cz: Float, r: Float, kind: Int, color: FloatArray, t: Float, eclipse: Float, alpha: Float, tex: Int) {
        if (prog == 0) return
        GLES20.glUseProgram(prog)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex); GLES20.glUniform1i(uS, 0)
        GLES20.glUniformMatrix4fv(uP, 1, false, proj, 0)
        GLES20.glUniform1f(uK, kind.toFloat()); GLES20.glUniform1f(uT, t); GLES20.glUniform1f(uE, eclipse); GLES20.glUniform1f(uA, alpha)
        GLES20.glUniform3f(uSc, color[0], color[1], color[2])
        quad.position(0); GLES20.glVertexAttribPointer(aQ, 2, GLES20.GL_FLOAT, false, 0, quad); GLES20.glEnableVertexAttribArray(aQ)
        val body = r * SIZE[kind.coerceIn(0, 5)]
        if (kind == 4) {
            // the twins circle each other (the orbit tipped towards you, so one passes in front of the other)
            for (j in 0..1) {
                val a = t * 0.25f + j * PI.toFloat()
                one(cx + cos(a) * r * 0.95f, cy + sin(a) * r * 0.30f, cz + sin(a) * r * 0.2f, body, 3.1f * j)
            }
        } else one(cx, cy, cz, body, 0f)
        GLES20.glDisableVertexAttribArray(aQ)
    }
    private fun one(x: Float, y: Float, z: Float, body: Float, seed: Float) {
        GLES20.glUniform3f(uC, x, y, z); GLES20.glUniform1f(uH, body * E); GLES20.glUniform1f(uSeed, seed)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private val FS = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        uniform float k; uniform float t; uniform float e; uniform float a; uniform float seed; uniform vec3 sc; uniform sampler2D s;
        varying vec2 v;
        float h(vec3 p){ p=fract(p*0.3183099+vec3(0.71,0.113,0.419)); p*=17.0; return fract(p.x*p.y*p.z*(p.x+p.y+p.z)); }
        float n3(vec3 x){ vec3 i=floor(x); vec3 f=fract(x); f=f*f*(3.0-2.0*f);
          return mix(mix(mix(h(i),h(i+vec3(1.0,0.0,0.0)),f.x),mix(h(i+vec3(0.0,1.0,0.0)),h(i+vec3(1.0,1.0,0.0)),f.x),f.y),
                     mix(mix(h(i+vec3(0.0,0.0,1.0)),h(i+vec3(1.0,0.0,1.0)),f.x),mix(h(i+vec3(0.0,1.0,1.0)),h(i+vec3(1.0,1.0,1.0)),f.x),f.y),f.z); }
        float fbm(vec3 p){ float r=0.0; float m=0.5; for(int i=0;i<4;i++){ r+=m*n3(p); p=p*2.03+vec3(1.7); m*=0.5; } return r; }
        vec2 vor(vec3 p){ vec3 i=floor(p); vec3 f=fract(p); float d1=8.0; float d2=8.0;
          for(int x=-1;x<=1;x++) for(int y=-1;y<=1;y++) for(int z=-1;z<=1;z++){
            vec3 g=vec3(float(x),float(y),float(z)); vec3 o=vec3(h(i+g),h(i+g+7.1),h(i+g+13.7)); vec3 r=g+o-f; float d=dot(r,r);
            if(d<d1){ d2=d1; d1=d; } else if(d<d2){ d2=d; } }
          return vec2(sqrt(d1),sqrt(d2)); }
        vec3 ry(vec3 n,float an){ float c=cos(an); float s2=sin(an); return vec3(n.x*c+n.z*s2, n.y, -n.x*s2+n.z*c); }
        vec3 rax(vec3 w,vec3 ax,float an){ return w*cos(an)+cross(ax,w)*sin(an)+ax*dot(ax,w)*(1.0-cos(an)); }
        void main(){
          vec2 p=v*2.6; vec2 d=p;
          if(k>0.5 && k<1.5) d.y/=0.72;                                  // Cobre: squashed by its spin
          float br=(k>1.5 && k<2.5)? 1.0+0.035*sin(t*0.7) : 1.0;          // Brasa: breathing
          d/=br;
          float r2=dot(d,d); float r=sqrt(r2);
          vec3 hot=mix(sc,vec3(1.0,0.95,0.85),0.45);
          vec3 col=vec3(0.0);
          if(r2<1.0){
            float z=sqrt(1.0-r2); vec3 n=vec3(d,z); float limb=0.62+0.38*z;
            if(k<0.5){                                                     // Auren: the real picture, turning slowly
              float an=0.22*sin(t*0.035); vec2 m=vec2(n.x*cos(an)+n.z*sin(an), n.y);
              vec2 u=vec2(0.5+m.x*0.335, 0.5-m.y*0.335);
              col=texture2D(s,u).rgb*(0.93+0.07*sin(u.x*70.0+t*0.9)*sin(u.y*64.0-t*0.7))*(0.8+0.2*z);
            } else if(k<1.5){                                              // Cobre: bands swept round by the spin
              vec3 m=ry(n,t*0.5); float w=fbm(m*2.5+vec3(0.0,0.0,t*0.03));
              float band=0.5+0.5*sin(m.y*20.0+w*5.0);
              col=mix(sc*0.45,hot,band)*limb;
            } else if(k<2.5){                                              // Brasa: giant boiling cells, glowing cracks
              vec3 m=ry(n,t*0.02); vec2 c=vor(m*3.2+vec3(t*0.03));
              float edge=1.0-smoothstep(0.0,0.12,c.y-c.x);
              float cell=0.55+0.45*(1.0-c.x)*(0.6+0.8*fbm(m*6.0+vec3(t*0.1)));
              col=sc*0.85*cell*limb+vec3(1.0,0.8,0.35)*edge*(0.9+0.3*sin(t*1.3+c.x*9.0));
              col*=0.75+0.25*smoothstep(1.0,0.6,r2);
            } else if(k<3.5){                                              // Cian: crystal facets that sparkle
              vec3 m=ry(n,t*0.3); vec3 cp=m*4.0; vec2 c=vor(cp);
              float face=h(floor(cp+0.5)*1.7+vec3(seed));
              float edge=1.0-smoothstep(0.0,0.07,c.y-c.x);
              float sp=pow(max(0.0,sin(t*3.0+face*40.0)),18.0);
              col=mix(sc*0.7,vec3(0.85,1.0,1.0),face*0.6)*limb+vec3(0.8,1.0,1.0)*edge*0.7+vec3(1.0)*sp*1.2;
            } else if(k<4.5){                                              // Albor: spiral storms
              vec3 m=ry(n,t*0.15+seed);
              vec3 c1=normalize(vec3(0.4,0.35,0.85)); vec3 c2=normalize(vec3(-0.55,-0.3,0.78));
              float d1=distance(m,c1); float d2=distance(m,c2);
              vec3 w=rax(m,c1,3.5*exp(-d1*3.0)); w=rax(w,c2,-3.0*exp(-d2*3.0));
              float f=fbm(w*4.0+vec3(t*0.02));
              col=mix(sc*0.5,vec3(0.92,0.97,1.0),smoothstep(0.35,0.75,f))*limb;
              col+=vec3(0.9,0.95,1.0)*(exp(-d1*10.0)+exp(-d2*10.0))*0.5;
            } else {                                                       // Umbra: dark spots, an ageing Sun
              vec3 m=ry(n,t*0.015); float f=fbm(m*3.0+vec3(seed)); float spots=smoothstep(0.56,0.63,f);
              float gran=fbm(m*14.0+vec3(t*0.05));
              col=sc*(0.75+0.35*gran)*(1.0-0.8*spots)*limb;
            }
            col*=(1.0-0.92*e);
          } else {
            float g=exp(-(r-1.0)*3.0);
            if(k<0.5){
              vec2 u=vec2(0.5+p.x*0.335, 0.5-p.y*0.335);
              col=texture2D(s,u).rgb*(0.88+0.12*sin(atan(p.y,p.x)*6.0+t*0.35+r*4.0))*smoothstep(1.49,1.25,length(p));
              col+=sc*0.10*g;
            } else if(k<1.5){
              col=sc*0.35*g;
              float st=exp(-abs(p.y)*7.0)*exp(-max(abs(p.x)-1.0,0.0)*1.3)*(0.7+0.3*sin(abs(p.x)*9.0-t*4.0));
              col+=hot*st*0.8;
            } else if(k<2.5){ col=sc*0.55*exp(-(r-1.0)*1.6); }
            else if(k<3.5){
              col=hot*0.5*g;
              float sp=exp(-abs(p.x)*28.0)+exp(-abs(p.y)*28.0)+0.6*(exp(-abs(p.x-p.y)*22.0)+exp(-abs(p.x+p.y)*22.0));
              col+=vec3(0.85,1.0,1.0)*sp*exp(-r*0.8)*(0.8+0.2*sin(t*2.0));
            } else { col=sc*0.38*g; }
            col*=(1.0+0.6*e);                                              // the corona blazes in an eclipse
          }
          if(k>4.5){
            // Umbra's tilted dust ring: the half behind the Sun is hidden by it
            float tl=0.3; vec2 rp=vec2(p.x*cos(tl)+p.y*sin(tl), -p.x*sin(tl)+p.y*cos(tl));
            float rr=length(vec2(rp.x, rp.y/0.26));
            float band=smoothstep(1.35,1.45,rr)*smoothstep(2.25,2.1,rr);
            float dust=0.55+0.45*fbm(vec3(rr*6.0, atan(rp.y,rp.x)*2.0, 1.0));
            bool behind=rp.y>0.0 && r2<1.0;
            if(!behind) col=col*(1.0-band*0.55)+sc*0.6*band*dust*(1.0-0.7*e);
            // a dark moon crossing now and then
            float mt=fract(t*0.045); vec2 mc=vec2(-2.4+mt*4.8, 0.25); float md=length(p-mc);
            col*=mix(0.04,1.0,smoothstep(0.24,0.27,md));
          }
          col*=smoothstep(2.6,2.05,length(p));                            // fade out before the square's edge (no visible box)
          gl_FragColor=vec4(col*a,1.0);
        }
    """
}
