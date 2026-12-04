package com.keybroth.live;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Server lokal kecil di tab: menyajikan halaman aplikasi lewat HTTP ke HP, dan meneruskan
 * pesan WebSocket antara tab dan HP (hub). Tidak mengerti isi pesan, hanya meneruskan.
 * Kanal: ch=c (kontrol, kecil dan cepat) dan ch=f (file besar) supaya ping tidak antre di belakang file.
 */
public class KbHub {
  public interface Html { byte[] get() throws IOException; }

  private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
  private final Html html;
  private byte[] htmlCache;
  private ServerSocket server;
  private volatile boolean running;
  private final Client[] tab = new Client[2];
  private final List<Client> phones = new CopyOnWriteArrayList<>();


  private byte[] leanCache, leanGz;

  private static int indexOf(byte[] a, byte[] p, int from) {
    outer:
    for (int i = from; i <= a.length - p.length; i++) {
      for (int j = 0; j < p.length; j++) if (a[i + j] != p[j]) continue outer;
      return i;
    }
    return -1;
  }

  private static byte[] makeLean(byte[] h) {
    byte[] k = "id=\"padData\">".getBytes(StandardCharsets.ISO_8859_1);
    int i = indexOf(h, k, 0);
    if (i < 0) return h;
    i += k.length;
    int e = indexOf(h, "</script>".getBytes(StandardCharsets.ISO_8859_1), i);
    if (e < 0) return h;
    byte[] r = new byte[h.length - (e - i) + 2];
    System.arraycopy(h, 0, r, 0, i);
    r[i] = '{'; r[i + 1] = '}';
    System.arraycopy(h, e, r, i + 2, h.length - e);
    return r;
  }

  private static byte[] gzip(byte[] d) throws IOException {
    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
    try (java.util.zip.GZIPOutputStream g = new java.util.zip.GZIPOutputStream(bo)) { g.write(d); }
    return bo.toByteArray();
  }

  public KbHub(Html h) { html = h; }

  public synchronized int start(int port) throws IOException {
    for (int i = 0; i < 10; i++) {
      ServerSocket s = new ServerSocket();
      try {
        s.setReuseAddress(true);
        s.bind(new InetSocketAddress(port + i));
        server = s;
        break;
      } catch (IOException e) {
        try { s.close(); } catch (Exception x) { }
        if (i == 9) throw e;
      }
    }
    running = true;
    Thread t = new Thread(this::acceptLoop, "kbhub-accept");
    t.setDaemon(true);
    t.start();
    return server.getLocalPort();
  }

  public synchronized void stop() {
    running = false;
    try { if (server != null) server.close(); } catch (Exception e) { }
    for (Client c : phones) c.close();
    for (Client c : tab) if (c != null) c.close();
    phones.clear();
  }

  private void acceptLoop() {
    while (running) {
      try {
        Socket s = server.accept();
        s.setTcpNoDelay(true);
        Thread th = new Thread(() -> handle(s), "kbhub-conn");
        th.setDaemon(true);
        th.start();
      } catch (IOException e) {
        if (!running) break;
      }
    }
  }

  private static String readLine(InputStream in) throws IOException {
    StringBuilder sb = new StringBuilder();
    int c;
    while ((c = in.read()) != -1) {
      if (c == '\n') break;
      if (c != '\r') sb.append((char) c);
      if (sb.length() > 8192) throw new IOException("header terlalu panjang");
    }
    if (c == -1 && sb.length() == 0) return null;
    return sb.toString();
  }

  private void handle(Socket s) {
    try {
      s.setSoTimeout(15000);
      InputStream in = new BufferedInputStream(s.getInputStream(), 8192);
      OutputStream out = s.getOutputStream();
      String line = readLine(in);
      if (line == null) { s.close(); return; }
      String[] rl = line.split(" ");
      if (rl.length < 2) { s.close(); return; }
      Map<String, String> h = new HashMap<>();
      String l;
      while ((l = readLine(in)) != null && !l.isEmpty()) {
        int k = l.indexOf(':');
        if (k > 0) h.put(l.substring(0, k).trim().toLowerCase(Locale.ROOT), l.substring(k + 1).trim());
      }
      String path = rl[1];
      String q = "";
      int qi = path.indexOf('?');
      if (qi >= 0) { q = path.substring(qi + 1); path = path.substring(0, qi); }
      if ("websocket".equalsIgnoreCase(h.get("upgrade")) && path.equals("/ws")) {
        webSocket(s, in, out, h, q);
        return;
      }
      if (path.equals("/") || path.equals("/index.html")) {
        boolean lean = q.contains("p=1");
        boolean gz = h.getOrDefault("accept-encoding", "").contains("gzip");
        byte[] body;
        synchronized (this) {
          if (htmlCache == null) htmlCache = html.get();
          if (lean) {
            if (leanCache == null) leanCache = makeLean(htmlCache);
            body = leanCache;
            if (gz) { if (leanGz == null) leanGz = gzip(leanCache); body = leanGz; }
          } else body = htmlCache;
        }
        String head = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length
            + (lean && gz ? "\r\nContent-Encoding: gzip" : "")
            + "\r\nCache-Control: no-cache\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
      } else {
        String body = "tidak ada";
        out.write(("HTTP/1.1 404 Not Found\r\nContent-Length: " + body.length() + "\r\nConnection: close\r\n\r\n" + body).getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
      }
      s.close();
    } catch (Exception e) {
      try { s.close(); } catch (Exception x) { }
    }
  }

  private static Map<String, String> parseQuery(String q) {
    Map<String, String> m = new HashMap<>();
    for (String p : q.split("&")) {
      int k = p.indexOf('=');
      if (k > 0) m.put(p.substring(0, k), p.substring(k + 1));
    }
    return m;
  }

  private void webSocket(Socket s, InputStream in, OutputStream out, Map<String, String> h, String q) throws Exception {
    String key = h.get("sec-websocket-key");
    Map<String, String> qm = parseQuery(q);
    boolean isTab = "tab".equals(qm.get("role"));
    int ch = "f".equals(qm.get("ch")) ? 1 : 0;
    boolean loop = s.getInetAddress().isLoopbackAddress();
    if (key == null || (isTab && !loop)) {
      out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
      out.flush();
      s.close();
      return;
    }
    String acc = java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + GUID).getBytes(StandardCharsets.ISO_8859_1)));
    out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + acc + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
    out.flush();
    s.setSoTimeout(0);
    String pid = qm.get("id");
    if (pid == null) pid = "";
    pid = pid.replaceAll("[^A-Za-z0-9_-]", "");
    if (pid.length() > 24) pid = pid.substring(0, 24);
    if (pid.isEmpty()) pid = "p" + Long.toString(System.nanoTime() % 100000000L, 36);
    Client c = new Client(s, in, out, isTab, ch);
    c.pid = pid;
    register(c);
    try {
      c.readLoop();
    } catch (Exception e) {
      // putus
    } finally {
      unregister(c);
      c.close();
    }
  }

  private int phoneCount() {
    int n = 0;
    for (Client p : phones) if (p.ch == 0) n++;
    return n;
  }

  private void notifyTab() {
    Client t = tab[0];
    if (t != null) t.sendText("{\"t\":\"phone\",\"n\":" + phoneCount() + "}");
  }

  private void register(Client c) {
    if (c.isTab) {
      Client old;
      synchronized (this) { old = tab[c.ch]; tab[c.ch] = c; }
      if (old != null) old.close();
      if (c.ch == 0) {
        notifyTab();
        for (Client p : phones) if (p.ch == 0) c.sendText("{\"t\":\"hi\",\"pid\":\"" + p.pid + "\"}");
      }
    } else {
      for (Client o : phones) if (o.ch == c.ch && o.pid.equals(c.pid)) { phones.remove(o); o.close(); }
      phones.add(c);
      if (c.ch == 0) {
        notifyTab();
        Client t = tab[0];
        if (t != null) t.sendText("{\"t\":\"hi\",\"pid\":\"" + c.pid + "\"}");
      }
    }
  }

  private void unregister(Client c) {
    if (c.isTab) {
      synchronized (this) { if (tab[c.ch] == c) tab[c.ch] = null; }
    } else {
      phones.remove(c);
      if (c.ch == 0) {
        notifyTab();
        boolean still = false;
        for (Client o : phones) if (o.ch == 0 && o.pid.equals(c.pid)) still = true;
        Client t = tab[0];
        if (t != null && !still) t.sendText("{\"t\":\"bye\",\"pid\":\"" + c.pid + "\"}");
      }
    }
  }

  private void relay(Client from, int op, byte[] data) {
    if (from.isTab) {
      String to = null;
      if (op == 1) {
        // pesan teks dengan {"to":"id", ... } hanya dikirim ke satu HP
        if (data.length > 10 && data[0] == '{' && data[1] == '"' && data[2] == 't' && data[3] == 'o' && data[4] == '"' && data[5] == ':' && data[6] == '"') {
          int e = 7;
          while (e < data.length && data[e] != '"') e++;
          to = new String(data, 7, e - 7, StandardCharsets.ISO_8859_1);
        }
        if (from.ch == 1) from.tgt = to;
      } else {
        to = from.tgt;
      }
      for (Client p : phones) if (p.ch == from.ch && (to == null || to.equals(p.pid))) p.send(op, data);
    } else {
      Client t = tab[from.ch];
      if (t == null) return;
      if (op == 1 && data.length > 1 && data[0] == '{') {
        byte[] ins = ("{\"pid\":\"" + from.pid + "\",").getBytes(StandardCharsets.ISO_8859_1);
        byte[] nd = new byte[ins.length + data.length - 1];
        System.arraycopy(ins, 0, nd, 0, ins.length);
        System.arraycopy(data, 1, nd, ins.length, data.length - 1);
        data = nd;
      }
      t.send(op, data);
    }
  }

  private class Client {
    final Socket s; final InputStream in; final OutputStream out; final boolean isTab; final int ch;
    volatile String pid = "";
    volatile String tgt = null;
    private final Object wl = new Object();
    private volatile boolean dead;

    Client(Socket s, InputStream in, OutputStream out, boolean isTab, int ch) {
      this.s = s; this.in = in; this.out = out; this.isTab = isTab; this.ch = ch;
    }

    void sendText(String t) { send(1, t.getBytes(StandardCharsets.UTF_8)); }

    private final java.util.concurrent.LinkedBlockingQueue<byte[]> wq = new java.util.concurrent.LinkedBlockingQueue<>();
    private final java.util.concurrent.atomic.AtomicInteger wBytes = new java.util.concurrent.atomic.AtomicInteger();
    private boolean writerStarted;

    private void startWriter() {
      writerStarted = true;
      Thread w = new Thread(() -> {
        try {
          while (!dead) {
            byte[] f = wq.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS);
            if (f == null) continue;
            out.write(f);
            if (wq.isEmpty()) out.flush();
            wBytes.addAndGet(-f.length);
          }
        } catch (Exception e) {
          close();
        }
      }, "kbhub-write");
      w.setDaemon(true);
      w.start();
    }

    void send(int op, byte[] d) {
      if (dead) return;
      int n = d.length;
      byte[] hd;
      if (n < 126) hd = new byte[]{(byte) (0x80 | op), (byte) n};
      else if (n < 65536) hd = new byte[]{(byte) (0x80 | op), 126, (byte) (n >> 8), (byte) n};
      else hd = new byte[]{(byte) (0x80 | op), 127, 0, 0, 0, 0, (byte) (n >> 24), (byte) (n >> 16), (byte) (n >> 8), (byte) n};
      byte[] f = new byte[hd.length + n];
      System.arraycopy(hd, 0, f, 0, hd.length);
      System.arraycopy(d, 0, f, hd.length, n);
      synchronized (wl) { if (!writerStarted) startWriter(); }
      if (ch == 1) {
        while (!dead && wBytes.get() > 2 * 1024 * 1024) {
          try { Thread.sleep(2); } catch (InterruptedException e) { return; }
        }
      } else if (wBytes.get() > 1024 * 1024) {
        close();
        return;
      }
      wBytes.addAndGet(f.length);
      wq.add(f);
    }

    void close() {
      dead = true;
      try { s.close(); } catch (Exception e) { }
    }

    private void readFully(byte[] b, int off, int len) throws IOException {
      while (len > 0) {
        int r = in.read(b, off, len);
        if (r < 0) throw new EOFException();
        off += r; len -= r;
      }
    }

    void readLoop() throws IOException {
      ByteArrayOutputStream frag = null;
      int fragOp = 0;
      while (!dead) {
        int b0 = in.read();
        if (b0 < 0) return;
        int b1 = in.read();
        if (b1 < 0) return;
        int op = b0 & 0x0f;
        boolean fin = (b0 & 0x80) != 0;
        boolean masked = (b1 & 0x80) != 0;
        long len = b1 & 0x7f;
        if (len == 126) { byte[] e = new byte[2]; readFully(e, 0, 2); len = ((e[0] & 0xff) << 8) | (e[1] & 0xff); }
        else if (len == 127) { byte[] e = new byte[8]; readFully(e, 0, 8); len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | (e[i] & 0xff); }
        if (len > 64L * 1024 * 1024) return;
        byte[] mk = null;
        if (masked) { mk = new byte[4]; readFully(mk, 0, 4); }
        byte[] data = new byte[(int) len];
        readFully(data, 0, (int) len);
        if (mk != null) for (int i = 0; i < data.length; i++) data[i] ^= mk[i & 3];
        if (op == 8) return;
        if (op == 9) { send(10, data); continue; }
        if (op == 10) continue;
        if (op == 0) {
          if (frag == null) continue;
          frag.write(data);
          if (fin) { byte[] all = frag.toByteArray(); frag = null; relay(this, fragOp, all); }
        } else {
          if (fin) relay(this, op, data);
          else { frag = new ByteArrayOutputStream(); frag.write(data); fragOp = op; }
        }
      }
    }
  }
}
