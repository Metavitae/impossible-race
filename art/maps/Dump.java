import com.metavitae.impossiblerace.engine.*;
public class Dump { static float sizeX(long seed){ long z=seed+(-0x61c8864680b583ebL); z=(z^(z>>>30))*(-0x40a7b892e31b1a47L); z=(z^(z>>>27))*(-0x6b2fb644ecceee15L); z=z^(z>>>31); return 1.4f+((float)(z>>>40)/(float)(1L<<24))*1.1f; } public static void main(String[] a){ StringBuilder b=new StringBuilder("[");
 for(int k=0;k<30;k++){ Cosmos.Planet p=Cosmos.planet(k); float sx=sizeX(p.seed); Track t=Track.generate(p.seed,sx,Math.max(0.06f,Math.min(0.11f,0.55f/(1.5f/sx)))); float L=t.length(); int n=900; if(k>0)b.append(",\n"); b.append("{\"name\":\""+p.name+"\",\"rings\":"+p.rings+",\"p\":[");
  for(int i=0;i<=n;i++){ float s=L*i/n*0.99999f; float[] q=t.pose(s,0f); if(i>0)b.append(","); b.append(String.format(java.util.Locale.US,"[%.4f,%.4f,%.4f,%d]",q[0],q[1],q[2],t.drawFloorAt(s))); } b.append("]}"); }
 System.out.println(b.append("]")); } }
