import 'dart:async';

import 'package:cloud_firestore/cloud_firestore.dart';
import 'package:firebase_auth/firebase_auth.dart';
import 'package:flutter/material.dart';

import '../native_bridge.dart';

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> with WidgetsBindingObserver {
  CaptureStatus _status = const CaptureStatus();
  bool _battery = false;
  String _deviceId = '';
  String _deviceName = '';
  bool _reloading = false;
  Timer? _timer;

  User get _user => FirebaseAuth.instance.currentUser!;
  DocumentReference<Map<String, dynamic>> get _userDoc =>
      FirebaseFirestore.instance.collection('users').doc(_user.uid);

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _init();
    // Refresh while visible so "last saved" updates live.
    _timer = Timer.periodic(const Duration(seconds: 3), (_) => _refreshStatus());
  }

  @override
  void dispose() {
    _timer?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // Coming back from the system settings screens: re-check everything.
    if (state == AppLifecycleState.resumed) _refreshStatus();
  }

  Future<void> _init() async {
    final id = await NativeBridge.deviceId();
    if (!mounted) return;
    setState(() => _deviceId = id);
    await Future.wait([_refreshStatus(), _loadDeviceName()]);
  }

  Future<void> _refreshStatus() async {
    try {
      final s = await NativeBridge.status();
      final b = await NativeBridge.batteryUnrestricted();
      if (!mounted) return;
      setState(() {
        _status = s;
        _battery = b;
      });
    } catch (_) {/* native side not ready yet; next tick retries */}
  }

  Future<void> _loadDeviceName() async {
    try {
      final snap = await _userDoc.get();
      final children = (snap.data()?['children'] as List?) ?? const [];
      for (final c in children) {
        if (c is Map && c['deviceId'] == _deviceId) {
          // Entries can be missing a name; never assume a field exists.
          final name = c['childName'];
          if (mounted) setState(() => _deviceName = name is String ? name : '');
          return;
        }
      }
    } catch (e) {
      _snack('Could not load device name: $e');
    }
  }

  /// Adds this phone to the parent's children list, or renames it if it's already there.
  Future<void> _saveDeviceName(String name) async {
    try {
      await FirebaseFirestore.instance.runTransaction((tx) async {
        final snap = await tx.get(_userDoc);
        final raw = (snap.data()?['children'] as List?) ?? const [];
        final children = raw
            .whereType<Map>()
            .map((e) => Map<String, dynamic>.from(e))
            .toList();
        final i = children.indexWhere((c) => c['deviceId'] == _deviceId);
        if (i >= 0) {
          children[i]['childName'] = name;
        } else {
          children.add({'deviceId': _deviceId, 'childName': name});
        }
        tx.update(_userDoc, {'children': children});
      });
      if (mounted) setState(() => _deviceName = name);
      _snack('Device name saved');
    } catch (e) {
      _snack('Could not save name: $e');
    }
  }

  Future<void> _editDeviceName() async {
    final controller = TextEditingController(text: _deviceName);
    final name = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Device name'),
        content: TextField(
          controller: controller,
          autofocus: true,
          textCapitalization: TextCapitalization.words,
          decoration: const InputDecoration(hintText: 'e.g. Vaibhav'),
        ),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Cancel')),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, controller.text.trim()),
            child: const Text('Save'),
          ),
        ],
      ),
    );
    if (name != null && name.isNotEmpty) await _saveDeviceName(name);
  }

  Future<void> _reload() async {
    setState(() => _reloading = true);
    try {
      await NativeBridge.reload();
      await Future.delayed(const Duration(seconds: 2)); // let rules arrive
      await _refreshStatus();
      _snack('Reloaded · ${_status.rulesCount} rules loaded');
    } catch (e) {
      _snack('Reload failed: $e');
    } finally {
      if (mounted) setState(() => _reloading = false);
    }
  }

  Future<void> _logout() async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Log out?'),
        content: const Text('This phone will stop sending messages until you sign in again.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(ctx, true), child: const Text('Log out')),
        ],
      ),
    );
    if (ok == true) await FirebaseAuth.instance.signOut();
  }

  void _snack(String msg) {
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(msg)));
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Child App'),
        backgroundColor: const Color(0xFF2196F3),
        foregroundColor: Colors.white,
      ),
      body: RefreshIndicator(
        onRefresh: _refreshStatus,
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            _StatusCard(status: _status),
            const SizedBox(height: 16),
            _Section(children: [
              _Row(
                icon: Icons.notifications_active_outlined,
                color: Colors.indigo,
                title: 'Notification Access',
                value: _status.notificationAccess ? 'Yes' : 'No — tap to turn on',
                ok: _status.notificationAccess,
                onTap: NativeBridge.openNotificationAccess,
              ),
              _Row(
                icon: Icons.battery_charging_full,
                color: Colors.green,
                title: 'Battery unrestricted',
                value: _battery ? 'Yes' : 'No — tap to allow (keeps it running)',
                ok: _battery,
                onTap: _battery ? null : NativeBridge.requestBatteryUnrestricted,
              ),
              _Row(
                icon: Icons.badge_outlined,
                color: Colors.amber.shade800,
                title: 'Device ID',
                value: _deviceId.isEmpty ? '…' : _deviceId,
              ),
              _Row(
                icon: Icons.edit_outlined,
                color: Colors.teal,
                title: 'Device Name',
                value: _deviceName.isEmpty ? 'Not set — tap to set' : _deviceName,
                ok: _deviceName.isNotEmpty,
                onTap: _editDeviceName,
              ),
              _Row(
                icon: Icons.sync,
                color: Colors.blue,
                title: 'Reload',
                value: _reloading ? 'Reloading…' : 'Reload rules and reconnect',
                onTap: _reloading ? null : _reload,
              ),
            ]),
            const SizedBox(height: 16),
            _Section(children: [
              _Row(
                icon: Icons.logout,
                color: Colors.red,
                title: 'Log out',
                value: _user.email ?? '',
                onTap: _logout,
              ),
            ]),
          ],
        ),
      ),
    );
  }
}

String _when(DateTime? t) {
  if (t == null) return '';
  final d = DateTime.now().difference(t);
  if (d.inSeconds < 60) return 'just now';
  if (d.inMinutes < 60) return '${d.inMinutes} min ago';
  if (d.inHours < 24) return '${d.inHours} h ago';
  String two(int n) => n.toString().padLeft(2, '0');
  return '${two(t.day)}/${two(t.month)} ${two(t.hour)}:${two(t.minute)}';
}

class _StatusCard extends StatelessWidget {
  final CaptureStatus status;
  const _StatusCard({required this.status});

  @override
  Widget build(BuildContext context) {
    final s = status;
    Color color;
    IconData icon;
    String headline;
    String detail;

    if (!s.notificationAccess) {
      (color, icon, headline) = (Colors.red, Icons.error_outline, 'Not capturing');
      detail = 'Turn on Notification Access below.';
    } else if (!s.signedIn) {
      (color, icon, headline) = (Colors.red, Icons.error_outline, 'Not capturing');
      detail = 'Signed out. Log out and sign in again.';
    } else if (!s.listenerConnected) {
      (color, icon, headline) = (Colors.orange, Icons.hourglass_empty, 'Connecting…');
      detail = 'If this stays, tap Reload.';
    } else if (s.rulesCount == 0) {
      (color, icon, headline) = (Colors.orange, Icons.rule, 'No rules loaded');
      detail = 'Add rules in the parent app, then tap Reload.';
    } else if (s.hasActiveError) {
      (color, icon, headline) = (Colors.red, Icons.error_outline, 'Problem saving');
      detail = s.lastError;
    } else {
      (color, icon, headline) = (Colors.green, Icons.check_circle, 'Capturing');
      detail = '${s.rulesCount} rules active';
    }

    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.08),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: color.withValues(alpha: 0.35)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(children: [
            Icon(icon, color: color, size: 28),
            const SizedBox(width: 10),
            Text(headline,
                style: TextStyle(fontSize: 20, fontWeight: FontWeight.bold, color: color)),
          ]),
          const SizedBox(height: 6),
          Text(detail),
          const Divider(height: 24),
          Text(
            s.lastCaptureAt == null
                ? 'Nothing saved yet'
                : 'Last saved: ${s.lastCaptureTitle} · ${_when(s.lastCaptureAt)}',
            style: TextStyle(color: Colors.grey[700]),
          ),
          if (s.lastError.isNotEmpty && !s.hasActiveError) ...[
            const SizedBox(height: 4),
            Text('Earlier error: ${s.lastError} · ${_when(s.lastErrorAt)}',
                style: TextStyle(color: Colors.grey[500], fontSize: 12)),
          ],
        ],
      ),
    );
  }
}

class _Section extends StatelessWidget {
  final List<Widget> children;
  const _Section({required this.children});

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(16),
      ),
      child: Column(children: children),
    );
  }
}

class _Row extends StatelessWidget {
  final IconData icon;
  final Color color;
  final String title;
  final String value;
  final bool? ok;
  final VoidCallback? onTap;

  const _Row({
    required this.icon,
    required this.color,
    required this.title,
    required this.value,
    this.ok,
    this.onTap,
  });

  @override
  Widget build(BuildContext context) {
    return ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6),
      leading: CircleAvatar(
        radius: 22,
        backgroundColor: color.withValues(alpha: 0.12),
        child: Icon(icon, color: color),
      ),
      title: Text(title, style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w500)),
      subtitle: Text(
        value,
        style: TextStyle(color: ok == false ? Colors.red[400] : Colors.grey[600]),
      ),
      trailing: onTap == null ? null : const Icon(Icons.chevron_right, color: Colors.grey),
      onTap: onTap,
    );
  }
}
