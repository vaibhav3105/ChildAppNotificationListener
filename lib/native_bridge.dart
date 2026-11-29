import 'package:flutter/services.dart';

/// Snapshot of what the native capture service is doing, so failures are visible
/// on screen instead of silent.
class CaptureStatus {
  final bool notificationAccess;
  final bool listenerConnected;
  final bool signedIn;
  final int rulesCount;
  final DateTime? rulesAt;
  final String lastCaptureTitle;
  final DateTime? lastCaptureAt;
  final String lastError;
  final DateTime? lastErrorAt;

  const CaptureStatus({
    this.notificationAccess = false,
    this.listenerConnected = false,
    this.signedIn = false,
    this.rulesCount = 0,
    this.rulesAt,
    this.lastCaptureTitle = '',
    this.lastCaptureAt,
    this.lastError = '',
    this.lastErrorAt,
  });

  static DateTime? _time(Object? ms) {
    final v = ms is int ? ms : int.tryParse('$ms');
    return (v == null || v <= 0) ? null : DateTime.fromMillisecondsSinceEpoch(v);
  }

  factory CaptureStatus.fromMap(Map<String, dynamic> m) => CaptureStatus(
        notificationAccess: m['notificationAccess'] == true,
        listenerConnected: m['listenerConnected'] == true,
        signedIn: m['signedIn'] == true,
        rulesCount: (m['rulesCount'] as int?) ?? 0,
        rulesAt: _time(m['rulesAt']),
        lastCaptureTitle: (m['lastCaptureTitle'] as String?) ?? '',
        lastCaptureAt: _time(m['lastCaptureAt']),
        lastError: (m['lastError'] as String?) ?? '',
        lastErrorAt: _time(m['lastErrorAt']),
      );

  /// An error only matters if nothing has been saved successfully since.
  bool get hasActiveError =>
      lastError.isNotEmpty &&
      (lastCaptureAt == null || (lastErrorAt != null && lastErrorAt!.isAfter(lastCaptureAt!)));
}

class NativeBridge {
  static const _ch = MethodChannel('child/native');

  static Future<String> deviceId() async =>
      (await _ch.invokeMethod<String>('deviceId')) ?? '';

  static Future<void> openNotificationAccess() =>
      _ch.invokeMethod('openNotificationAccess');

  static Future<bool> batteryUnrestricted() async =>
      (await _ch.invokeMethod<bool>('batteryUnrestricted')) ?? false;

  static Future<void> requestBatteryUnrestricted() =>
      _ch.invokeMethod('requestBatteryUnrestricted');

  /// Re-load rules from Firebase and reconnect the notification listener.
  static Future<void> reload() => _ch.invokeMethod('reload');

  static Future<CaptureStatus> status() async {
    final m = await _ch.invokeMapMethod<String, dynamic>('status') ?? {};
    return CaptureStatus.fromMap(m);
  }
}
