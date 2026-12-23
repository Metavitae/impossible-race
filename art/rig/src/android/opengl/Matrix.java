package android.opengl;
public class Matrix {
 public static void setIdentityM(float[] m,int o){for(int i=0;i<16;i++)m[o+i]=i%5==0?1:0;}
 public static void multiplyMM(float[] r,int ro,float[] a,int ao,float[] b,int bo){float[] t=new float[16];for(int i=0;i<4;i++)for(int j=0;j<4;j++){float s=0;for(int k=0;k<4;k++)s+=a[ao+k*4+j]*b[bo+i*4+k];t[i*4+j]=s;}System.arraycopy(t,0,r,ro,16);}
 public static void multiplyMV(float[] r,int ro,float[] a,int ao,float[] v,int vo){float[] t=new float[4];for(int j=0;j<4;j++)for(int k=0;k<4;k++)t[j]+=a[ao+k*4+j]*v[vo+k];System.arraycopy(t,0,r,ro,4);}
 public static void translateM(float[] m,int o,float x,float y,float z){for(int i=0;i<4;i++)m[o+12+i]+=m[o+i]*x+m[o+4+i]*y+m[o+8+i]*z;}
 public static void scaleM(float[] m,int o,float x,float y,float z){for(int i=0;i<4;i++){m[o+i]*=x;m[o+4+i]*=y;m[o+8+i]*=z;}}
 public static void setRotateM(float[] r,int o,float a,float x,float y,float z){double q=Math.toRadians(a),s=Math.sin(q),c=Math.cos(q),l=Math.sqrt(x*x+y*y+z*z);double X=x/l,Y=y/l,Z=z/l,n=1-c;
  double[] v={X*X*n+c,X*Y*n+Z*s,X*Z*n-Y*s,0,X*Y*n-Z*s,Y*Y*n+c,Y*Z*n+X*s,0,X*Z*n+Y*s,Y*Z*n-X*s,Z*Z*n+c,0,0,0,0,1};for(int i=0;i<16;i++)r[o+i]=(float)v[i];}
 public static void rotateM(float[] m,int o,float a,float x,float y,float z){float[] r=new float[16];setRotateM(r,0,a,x,y,z);multiplyMM(m,o,m.clone(),o,r,0);}
 public static void perspectiveM(float[] m,int o,float fy,float as,float n,float f){for(int i=0;i<16;i++)m[o+i]=0;float t=(float)(1/Math.tan(Math.toRadians(fy)/2));m[o]=t/as;m[o+5]=t;m[o+10]=(f+n)/(n-f);m[o+11]=-1;m[o+14]=2*f*n/(n-f);}
 public static void setLookAtM(float[] m,int o,float ex,float ey,float ez,float cx,float cy,float cz,float ux,float uy,float uz){double fx=cx-ex,fy=cy-ey,fz=cz-ez,l=Math.sqrt(fx*fx+fy*fy+fz*fz);fx/=l;fy/=l;fz/=l;double sx=fy*uz-fz*uy,sy=fz*ux-fx*uz,sz=fx*uy-fy*ux;l=Math.sqrt(sx*sx+sy*sy+sz*sz);sx/=l;sy/=l;sz/=l;double vx=sy*fz-sz*fy,vy=sz*fx-sx*fz,vz=sx*fy-sy*fx;
  double[] v={sx,vx,-fx,0,sy,vy,-fy,0,sz,vz,-fz,0,0,0,0,1};for(int i=0;i<16;i++)m[o+i]=(float)v[i];translateM(m,o,-ex,-ey,-ez);}
 public static boolean invertM(float[] r,int ro,float[] m,int mo){double[][] a=new double[4][8];for(int i=0;i<4;i++){for(int j=0;j<4;j++)a[i][j]=m[mo+j*4+i];a[i][4+i]=1;}
  for(int c=0;c<4;c++){int p=c;for(int i=c;i<4;i++)if(Math.abs(a[i][c])>Math.abs(a[p][c]))p=i;if(Math.abs(a[p][c])<1e-14)return false;double[] t=a[c];a[c]=a[p];a[p]=t;double d=a[c][c];for(int j=0;j<8;j++)a[c][j]/=d;for(int i=0;i<4;i++)if(i!=c){double k=a[i][c];for(int j=0;j<8;j++)a[i][j]-=k*a[c][j];}}
  for(int i=0;i<4;i++)for(int j=0;j<4;j++)r[ro+j*4+i]=(float)a[i][4+j];return true;}
 public static void transposeM(float[] r,int ro,float[] m,int mo){for(int i=0;i<4;i++)for(int j=0;j<4;j++)r[ro+i*4+j]=m[mo+j*4+i];}
}
