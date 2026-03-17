import 'dart:async';
import 'dart:typed_data';
import 'package:flutter/services.dart';

class UsbSerialLocal {
  static const MethodChannel _channel =
      MethodChannel('usb_serial_local');
  static const EventChannel _eventChannel =
      EventChannel('usb_serial_local_stream');

  // ---------------------------------------------------------------------------
  // Incoming SERIAL data stream (FTDI / CP210 / Prolific)
  // ---------------------------------------------------------------------------
  static Stream<Uint8List> get onData {
    return _eventChannel
        .receiveBroadcastStream()
        .map<Uint8List>((event) {
      if (event == null) return Uint8List(0);

      if (event is Uint8List) return event;
      if (event is List<int>) return Uint8List.fromList(event);

      if (event is List<dynamic>) {
        return Uint8List.fromList(
          event.whereType<int>().toList(),
        );
      }

      return Uint8List(0);
    });
  }

  // ---------------------------------------------------------------------------
  // List connected USB devices
  // ---------------------------------------------------------------------------
  static Future<List<Map<String, dynamic>>> listDevices() async {
    try {
      final res = await _channel.invokeMethod<dynamic>('listDevices');
      if (res == null) return [];

      return (res as List)
          .whereType<Map>()
          .map<Map<String, dynamic>>(
            (e) => Map<String, dynamic>.from(e),
          )
          .toList();
    } catch (_) {
      return [];
    }
  }

  // ---------------------------------------------------------------------------
  // Request USB permission
  // ---------------------------------------------------------------------------
  static Future<bool> requestPermission(int vid, int pid) async {
    try {
      final res = await _channel.invokeMethod<bool>(
        'requestPermission',
        {'vid': vid, 'pid': pid},
      );
      return res == true;
    } catch (_) {
      return false;
    }
  }

  // ---------------------------------------------------------------------------
  // Open SERIAL USB device (FTDI / CP210 / PL2303)
  // ---------------------------------------------------------------------------
  static Future<bool> openUsbDevice(int vid, int pid) async {
    try {
      final res = await _channel.invokeMethod<bool>(
        'openUsbDevice',
        {'vid': vid, 'pid': pid},
      );
      return res == true;
    } catch (_) {
      return false;
    }
  }

  // ---------------------------------------------------------------------------
  // Close USB device
  // ---------------------------------------------------------------------------
  static Future<void> closeDevice() async {
    try {
      await _channel.invokeMethod('closeDevice');
    } catch (_) {}
  }
}
