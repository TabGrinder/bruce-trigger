package com.tabgrinder.brucetrigger;

import android.hardware.usb.*;

/** Verified native Espressif USB CDC descriptors only. No USB-UART or JTAG claims. */
final class UsbProfile {
  final UsbInterface control, data;
  final UsbEndpoint input, output;
  final String kind;
  // Snapshot descriptor metadata at selection time. After USB detach, Android
  // getters can throw even while the UI is rendering status or collecting logs.
  final int controlId, dataId, inputPacketSize, outputPacketSize;
  final String usbId;
  private UsbProfile(UsbInterface c, UsbInterface d, UsbEndpoint i, UsbEndpoint o,
      String k, int cId, int dId, int inSize, int outSize, int vid, int pid) {
    control=c;data=d;input=i;output=o;kind=k;
    controlId=cId;dataId=dId;inputPacketSize=inSize;outputPacketSize=outSize;
    usbId=String.format(java.util.Locale.ROOT,"%04X:%04X",vid,pid);
  }

  static UsbProfile find(UsbDevice device) {
    // USB descriptors may become unavailable during detach/reenumeration.
    // Treat an inconsistent read as unsupported instead of crashing the UI.
    try {
      return findAttached(device);
    } catch (RuntimeException detachedOrInvalidDescriptor) {
      return null;
    }
  }

  private static UsbProfile findAttached(UsbDevice device) {
    if (device == null) return null;
    int vid=device.getVendorId(), pid=device.getProductId();
    if (vid != 0x303a) return null;
    // 1001: Serial/JTAG; 4000..4007: esp_tinyusb default PID family.
    // 0002: Arduino-ESP32's default native USB-OTG PID. Not all devices
    // using these values expose CDC; descriptors and Bruce 'info' still gate use.
    if (pid!=0x1001 && pid!=0x0002 && (pid<0x4000 || pid>0x4007)) return null;
    int count=device.getInterfaceCount();
    if(count<2 || count>12) return null;
    UsbInterface control=null,data=null;
    UsbEndpoint in=null,out=null;
    // Two distinct interfaces with the same numeric id are ambiguous for
    // Android claimInterface. Reject them rather than guessing which port to use.
    java.util.Set<Integer> interfaceIds=new java.util.HashSet<>();
    for(int n=0;n<count;n++) {
      UsbInterface itf=device.getInterface(n);
      if(itf==null) return null;
      int interfaceId=itf.getId();
      if(interfaceId<0 || !interfaceIds.add(interfaceId)) return null;
      // Ignore unrelated HID/JTAG interfaces, including their alternative settings.
      // Never claim, inspect endpoints of or write to those interfaces.
      boolean acm = itf.getInterfaceClass()==2 && itf.getInterfaceSubclass()==2;
      boolean dataCdc = itf.getInterfaceClass()==10;
      if(!acm && !dataCdc) continue;
      if(itf.getAlternateSetting()!=0 || itf.getEndpointCount()>8) return null;
      if(acm) {
        if(control!=null) return null;
        // CDC ACM control endpoints are either absent or a single interrupt-IN
        // notification endpoint. Bulk or OUT endpoints imply the wrong interface.
        int notifications=itf.getEndpointCount();
        if(notifications<0 || notifications>1) return null;
        if(notifications==1) {
          UsbEndpoint notification=itf.getEndpoint(0);
          if(notification==null
              || notification.getType()!=UsbConstants.USB_ENDPOINT_XFER_INT
              || notification.getDirection()!=UsbConstants.USB_DIR_IN
              || notification.getMaxPacketSize()<1
              || notification.getMaxPacketSize()>512) return null;
        }
        control=itf;
      }
      if(itf.getInterfaceClass()!=10) continue;
      if(data!=null || itf.getEndpointCount()!=2) return null;
      data=itf;
      for(int e=0;e<2;e++) {
        UsbEndpoint ep=itf.getEndpoint(e);
        if(ep==null || ep.getType()!=UsbConstants.USB_ENDPOINT_XFER_BULK
            || ep.getMaxPacketSize()<1 || ep.getMaxPacketSize()>512) return null;
        if(ep.getDirection()==UsbConstants.USB_DIR_IN) {if(in!=null)return null;in=ep;}
        else if(ep.getDirection()==UsbConstants.USB_DIR_OUT) {if(out!=null)return null;out=ep;}
        else return null;
      }
    }
    // Exactly one consecutive CDC ACM control/data pair, no ambiguous claims.
    // The control (or JTAG) interface is NEVER claimed or sent line-state requests.
    if(control==null || data==null || in==null || out==null) return null;
    int controlId=control.getId(), dataId=data.getId();
    int inSize=in.getMaxPacketSize(), outSize=out.getMaxPacketSize();
    if(controlId<0 || dataId!=controlId+1 || inSize<1 || inSize>512
        || outSize<1 || outSize>512) return null;
    String kind = pid==0x1001 ? "Espressif USB Serial/JTAG"
        : pid==0x0002 ? "Espressif Arduino native USB CDC (experimental)"
        : "Espressif TinyUSB CDC (experimental)";
    return new UsbProfile(control,data,in,out,kind,
        controlId,dataId,inSize,outSize,vid,pid);
  }
  static String id(UsbDevice d) {
    return String.format(java.util.Locale.ROOT,"%04X:%04X",d.getVendorId(),d.getProductId());
  }
}
