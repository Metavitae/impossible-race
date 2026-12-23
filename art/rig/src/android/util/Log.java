package android.util;
public class Log { public static int e(String a,String b){System.err.println(b);return 0;} public static int w(String a,String b){return e(a,b);} public static int i(String a,String b){return e(a,b);} public static int d(String a,String b){return 0;} public static int e(String a,String b,Throwable t){return e(a,b+t);} }
