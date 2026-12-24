package com.metavitae.impossiblerace.engine;

import java.io.*;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Several phones of one person (founder, Dec 23: "one owner of several devices", one shared season). No game and no Android in
 * here, so it can be tested on a computer and reused by other Kithe games. Three parts:
 *  - LINK: two phones agree on a secret key once. Both show the same six digits; only when a person says yes on both is it kept.
 *  - TALK: linked phones swap their saves, sealed with that key. Anyone else on the wifi can neither read nor fake them.
 *  - DECIDE: which save is newer. Each phone counts its own changes; a save that knows every change of the other is newer.
 *    When both moved on without each other, nobody guesses: the player is asked.
 */
public final class Twin {
    private Twin() {}
    public static final int MAX = 200_000;

    // ---------- decide ----------
    public enum Verdict { SAME, MINE, THEIRS, MERGE, ASK }
    public static TreeMap<Integer, Integer> clock(String s) {
        TreeMap<Integer, Integer> m = new TreeMap<>(); if (s == null) return m;
        for (String e : s.split(",")) { String[] f = e.split(":"); if (f.length == 2) try { m.put(Integer.parseInt(f[0]), Integer.parseInt(f[1])); } catch (NumberFormatException x) { } }
        return m;
    }
    public static String text(Map<Integer, Integer> m) { StringBuilder b = new StringBuilder(); for (Map.Entry<Integer, Integer> e : new TreeMap<>(m).entrySet()) { if (b.length() > 0) b.append(','); b.append(e.getKey()).append(':').append(e.getValue()); } return b.toString(); }
    public static String bump(String c, int id) { TreeMap<Integer, Integer> m = clock(c); Integer n = m.get(id); m.put(id, n == null ? 1 : n + 1); return text(m); }
    public static String join(String a, String b) { TreeMap<Integer, Integer> m = clock(a); for (Map.Entry<Integer, Integer> e : clock(b).entrySet()) { Integer n = m.get(e.getKey()); if (n == null || n < e.getValue()) m.put(e.getKey(), e.getValue()); } return text(m); }
    private static boolean knows(Map<Integer, Integer> a, Map<Integer, Integer> b) { for (Map.Entry<Integer, Integer> e : b.entrySet()) { Integer n = a.get(e.getKey()); if (n == null || n < e.getValue()) return false; } return true; }
    /** fresh = nothing played yet. It only gives way when the two never met before: starting over on purpose is a real change. */
    public static Verdict decide(String mine, String mineHash, boolean mineFresh, String theirs, String theirsHash, boolean theirsFresh) {
        TreeMap<Integer, Integer> a = clock(mine), b = clock(theirs); boolean ab = knows(a, b), ba = knows(b, a);
        if (ab && ba) return mineHash.equals(theirsHash) ? Verdict.SAME : Verdict.ASK;
        if (mineHash.equals(theirsHash)) return Verdict.MERGE;
        if (ab) return Verdict.MINE; if (ba) return Verdict.THEIRS;
        boolean met = false; for (Integer k : a.keySet()) if (b.containsKey(k)) met = true;
        if (!met && mineFresh != theirsFresh) return mineFresh ? Verdict.THEIRS : Verdict.MINE;
        return Verdict.ASK;
    }

    // ---------- small tools ----------
    public static byte[] sha(byte[]... p) { try { MessageDigest d = MessageDigest.getInstance("SHA-256"); for (byte[] x : p) { d.update(new byte[]{(byte) (x.length >> 24), (byte) (x.length >> 16), (byte) (x.length >> 8), (byte) x.length}); d.update(x); } return d.digest(); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); } }
    public static String hash(String s) { return String.format("%064x", new BigInteger(1, sha(utf(s)))).substring(0, 24); }
    private static byte[] utf(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static void put(DataOutputStream o, byte[] b) throws IOException { o.writeInt(b.length); o.write(b); o.flush(); }
    private static byte[] get(DataInputStream i) throws IOException { int n = i.readInt(); if (n < 0 || n > MAX) throw new IOException("size"); byte[] b = new byte[n]; i.readFully(b); return b; }
    static byte[] seal(byte[] key, byte[] about, byte[] text) throws GeneralSecurityException {
        byte[] iv = new byte[12]; new SecureRandom().nextBytes(iv); Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv)); c.updateAAD(about);
        byte[] t = c.doFinal(text), r = Arrays.copyOf(iv, 12 + t.length); System.arraycopy(t, 0, r, 12, t.length); return r; }
    static byte[] open(byte[] key, byte[] about, byte[] s) throws GeneralSecurityException {
        if (s.length < 28) throw new GeneralSecurityException("short"); Cipher c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, Arrays.copyOf(s, 12))); c.updateAAD(about); return c.doFinal(s, 12, s.length - 12); }

    // ---------- link ----------
    /** Shows the six digits and waits for the person: true = the same number is on both phones. */
    public interface Ask { boolean same(String code) throws Exception; }
    public static final class Peer { public final int id; public final String name; public final byte[] key; Peer(int id, String name, byte[] key) { this.id = id; this.name = name; this.key = key; } }
    /** One side starts, the other answers. Returns the other phone, or null when anyone said no or anything was wrong. */
    public static Peer link(InputStream in, OutputStream out, boolean start, int id, String name, Ask ask) {
        try {
            DataInputStream i = new DataInputStream(in); DataOutputStream o = new DataOutputStream(out);
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC"); g.initialize(new ECGenParameterSpec("secp256r1")); KeyPair kp = g.generateKeyPair();
            byte[] mine = kp.getPublic().getEncoded(), hello = utf(id + "\n" + name), theirs, their;
            // the starter promises its key before it sees the other's: nobody in the middle can hunt for a pair with matching digits
            if (start) { put(o, sha(mine, hello)); theirs = get(i); their = get(i); put(o, mine); put(o, hello); }
            else { byte[] promise = get(i); put(o, mine); put(o, hello); theirs = get(i); their = get(i); if (!MessageDigest.isEqual(promise, sha(theirs, their))) return null; }
            KeyAgreement ka = KeyAgreement.getInstance("ECDH"); ka.init(kp.getPrivate()); ka.doPhase(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(theirs)), true);
            byte[] all = start ? sha(mine, theirs, hello, their) : sha(theirs, mine, their, hello), key = sha(utf("twin-key"), ka.generateSecret(), all);
            String code = String.format(Locale.US, "%06d", new BigInteger(1, sha(utf("twin-code"), all)).mod(BigInteger.valueOf(1_000_000)).intValue());
            boolean yes = ask.same(code); put(o, seal(key, utf(start ? "A" : "B"), utf(yes ? "yes" : "no")));
            if (!yes) return null;
            if (!new String(open(key, utf(start ? "B" : "A"), get(i)), StandardCharsets.UTF_8).equals("yes")) return null;
            String[] f = new String(their, StandardCharsets.UTF_8).split("\n", 2); int pid = Integer.parseInt(f[0]); if (pid == id) return null;
            String nm = f.length > 1 ? f[1] : ""; return new Peer(pid, nm.length() > 24 ? nm.substring(0, 24) : nm, key);
        } catch (Exception e) { return null; }
    }

    // ---------- talk ----------
    public interface Keys { byte[] of(int id); }
    public static final class Said { public final int id; public final String text; Said(int id, String text) { this.id = id; this.text = text; } }
    /** Swap one text with a linked phone. Fresh random numbers from both sides: an old recording of a talk can't be played back. */
    public static Said swap(InputStream in, OutputStream out, boolean start, int id, int other, Keys keys, String text) {
        try {
            DataInputStream i = new DataInputStream(in); DataOutputStream o = new DataOutputStream(out); byte[] n = new byte[16]; new SecureRandom().nextBytes(n);
            int who; byte[] m;
            if (start) { o.writeInt(id); put(o, n); m = get(i); who = other; } else { who = i.readInt(); m = get(i); put(o, n); }
            byte[] key = keys.of(who); if (key == null) return null;
            byte[] both = start ? sha(n, m) : sha(m, n), a = sha(utf("A"), both), b = sha(utf("B"), both);
            if (start) { put(o, seal(key, a, utf(text))); return new Said(who, new String(open(key, b, get(i)), StandardCharsets.UTF_8)); }
            String got = new String(open(key, a, get(i)), StandardCharsets.UTF_8); put(o, seal(key, b, utf(text))); return new Said(who, got);
        } catch (Exception e) { return null; }
    }
}
