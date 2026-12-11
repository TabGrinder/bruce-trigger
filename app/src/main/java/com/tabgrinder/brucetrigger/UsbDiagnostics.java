package com.tabgrinder.brucetrigger;

import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbInterface;
import java.util.List;

/** Local descriptor summary for voluntary diagnostics; no serial number, MAC or device path. */
final class UsbDiagnostics {
  private UsbDiagnostics() {}
  static String report(List<UsbDevice> devices) {
    if (devices == null || devices.isEmpty()) return "Android reported no USB devices. Check data cable, power and OTG.";
    StringBuilder b=new StringBuilder("Android USB descriptors (no serial numbers):");
    int n=0;
    for (UsbDevice d: devices) {
      if (d==null) continue;
      if (++n>8) {b.append("\nAdditional devices omitted.");break;}
      try {
        b.append("\n").append(UsbProfile.id(d));
        int interfaces=d.getInterfaceCount();
        b.append(" · interfaces=").append(interfaces);
        UsbProfile profile=UsbProfile.find(d);
        b.append(profile==null ? " · unsupported USB profile" : " · "+profile.kind);
        for(int k=0;k<Math.min(interfaces,12);k++) {
          UsbInterface itf=d.getInterface(k);
          if(itf!=null) b.append("\n  #").append(itf.getId())
              .append(" class=").append(itf.getInterfaceClass())
              .append(" subclass=").append(itf.getInterfaceSubclass())
              .append(" alt=").append(itf.getAlternateSetting());
        }
      } catch (RuntimeException detached) {
        // A device may disappear while Android is enumerating the USB bus.
        // Never expose its path or allow a diagnostics screen to crash the app.
        b.append("\n  USB descriptors changed or became unavailable; detect again.");
      }
    }
    return b.toString();
  }
}
