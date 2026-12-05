# Same-TV control recovery / 同电视连接静默恢复

## What was wrong / 原问题

After two failed foreground probes, `ConnectionHealth` asked `DeviceManager.recover()` to run the full device-connection path. That path explicitly disconnected the logical session, published an idle/connecting state, incremented its generation and replaced session-scoped page models. A quick socket reconnect therefore still briefly exposed the connection page before the normal page returned.

用户报告的是“先切到连接电视，瞬间连好后回到正常页”，不是应用图标解码或文件列表刷新。本轮修正的是上述状态迁移路径。

## New boundary / 新边界

`TvSession.repairControl(binding)` verifies and opens a replacement control socket, validates the same hardware identity, and swaps only the transport under the command lock. It does not publish Idle/Connecting, replace the Connected object, increment generation, overwrite the chosen device or clear page ViewModels.

- Same-session page state, app search/filter and file browsing models remain attached.
- The input transport is restored independently; no app catalog/icon reload is requested by recovery.
- Device identity mismatch closes the candidate and requires explicit user action; it is not silently accepted as another TV.
- Actual TV switches, explicit disconnection and forgetting a TV still use normal task-gated session transitions.
- Running writes keep their existing gate; recovery waits rather than replacing their logical target.

Control transport health is separate from the selected/authenticated logical session. UI uses `ConnectionHealth.status` to report pending or failed control recovery. Fast recovery has no banner. Slow recovery is shown after a short delay, and a failed recovery leaves a visible retry on the current page instead of pretending the link is healthy or tearing the page down.

## Test evidence / 验证

Eight added tests exercise the actual session class through a fake transport factory: retained Connected object and binding, restored commands, dial/handshake failure, identity mismatch, user disconnect racing with recovery, healthy probes, cancellation cleanup, and a live page-state observer which must never receive transient Idle/Connecting emissions. Platform I/O is injected through `TvTransportFactory`, without an Android Activity or mocked page behavior.

A separate authorized diagnostic connection to a MiTV-ANSP0 was deliberately closed and repaired with the compiled app session code. Recovery plus a successful probe took 246ms, retained the exact Connected object and binding key, and requested no app catalog. This did not close the phone's own connection or operate the TV's UI.

旧版手机试验中设置页位置能保留；应用页的连接页闪现由用户报告。新包尚需覆盖安装后进行同一手机的后台返回验收，不能把独立电视连接测试当成手机UI已经验收。

## Limits / 边界

If Android kills the entire process, its live sockets and in-memory page models are gone; cold startup still has to reconnect. This change does not add a persistent foreground service, bypass TV authorization or hide a failed connection. Background screen capture remains stopped by policy.

Version numbering stays at `0.0.1` / `versionCode = 1` as requested. The candidate uses the existing test signer, not a new production key; no automatic uninstall, downgrade or data wipe is performed.
