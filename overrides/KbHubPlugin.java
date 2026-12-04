package com.keybroth.live;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

@CapacitorPlugin(name = "KbHub")
public class KbHubPlugin extends Plugin {
  private KbHub hub;
  private int port;

  private JSArray ips() throws Exception {
    JSArray arr = new JSArray();
    for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
      if (!ni.isUp() || ni.isLoopback()) continue;
      for (InetAddress a : Collections.list(ni.getInetAddresses())) {
        if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
          JSObject o = new JSObject();
          o.put("name", ni.getName());
          o.put("ip", a.getHostAddress());
          arr.put(o);
        }
      }
    }
    return arr;
  }

  @PluginMethod
  public void start(PluginCall call) {
    try {
      if (hub == null) {
        hub = new KbHub(() -> {
          try (InputStream in = getContext().getAssets().open("public/index.html")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
          }
        });
        port = hub.start(call.getInt("port", 8765));
      }
      JSObject r = new JSObject();
      r.put("port", port);
      r.put("ips", ips());
      call.resolve(r);
    } catch (Exception e) {
      hub = null;
      call.reject(String.valueOf(e.getMessage()));
    }
  }

  @PluginMethod
  public void ips(PluginCall call) {
    try {
      JSObject r = new JSObject();
      r.put("port", port);
      r.put("ips", ips());
      call.resolve(r);
    } catch (Exception e) {
      call.reject(String.valueOf(e.getMessage()));
    }
  }

  @PluginMethod
  public void stop(PluginCall call) {
    if (hub != null) hub.stop();
    hub = null;
    call.resolve();
  }
}
