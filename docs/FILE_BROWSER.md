# TV file-browser navigation and actions / 电视文件页导航与操作

## Observed behavior / 本次观察

在修改前的手机运行版本中，进入子文件夹后列表被清空并显示目录读取提示；文件夹“更多”菜单以居中对话框呈现，内容只有删除与取消。源码只有每台电视最近一个目录的快照，普通目录导航总是重新读取。

上述为修改前运行版本的只读观察。候选版本的底部菜单、删除确认和新导航交互尚未完成覆盖安装后的视觉验收；真实删除、新建及上传操作也未在本轮设备验证中执行。

## Navigation / 导航

- [FileBrowserMemory](../app/src/main/java/app/tela/core/data/FileBrowserMemory.kt) retains display snapshots for up to **3 TVs**, **8 directories per TV**, and **6,000 file entries per TV**. A single directory is capped at 3,000 entries. Empty directories still consume a directory slot.
- Returning to a cached directory restores that directory's list and scroll position without a roots/list request. `/sdcard` and `/storage/emulated/0` share cache identity. Initial shared-storage discovery also retains the shared-root listing, avoiding a second fetch on the first parent return.
- First visits, evicted/invalidated directories, and manual Refresh still read from the TV. A refresh retains the displayed list until a new result arrives; failure is reported without replacing an already visible directory with an empty loading/error page.
- Toolbar Back and system Back both prefer the parent directory, then return to the device hub at the storage root. A user can still leave directly through the bottom device tab.
- There is no timer or background directory polling. External changes are visible after an explicit refresh or another justified read. Process death clears these caches.

Only roots, directory metadata and scroll positions are cached. Authorization, connection generations, document-provider URIs, pending confirmations and errors are not part of the display snapshot.

## File actions / 文件操作

[FilesScreen](../app/src/main/java/app/tela/feature/files/FilesScreen.kt) uses a bottom action sheet with file name, path and target TV. Folders offer Open folder; readable files offer Download, and writable-file locations offer Rename. Delete is visually separated as a destructive action rather than being the only red item in a large generic dialog.

Delete has a separate compact confirmation with the complete file/path/TV context in a scrollable body. The selected binding and parent are captured before confirmation. [TvFiles](../app/src/main/java/app/tela/core/data/TvFiles.kt) still validates the exact file snapshot against the TV before removal; path restrictions, target binding and the empty-directory-only limit remain in effect.

The visible list removes an entry only after the TV acknowledges deletion, then shows a brief success message. No full-directory reload is needed for that acknowledged removal. If an acknowledged directory removal invalidates the location the user entered meanwhile, the browser returns to its captured parent instead of caching a nonexistent folder. Failures or cancellation invalidate affected cache state and do not automatically retry deletion or report success.

Uploads, mkdir and rename invalidate the affected directory and its direct parent, and explicitly refresh when the visible folder needs the new result. Operation progress includes the target file name; an operation with no byte count shows Working rather than a misleading 0 B transfer.

## Async correctness / 异步结果保护

[FileBrowserSession](../app/src/main/java/app/tela/feature/files/FileBrowserSession.kt) has a content-version guard in addition to target-binding and navigation-request checks. Mutation start/completion invalidates reads captured before that change. A stale list response cannot reinsert an acknowledged deleted entry. Initial discovery uses the same guard.

The owner preserves pending invalidation across page disposal. Once its ViewModel is cleared, it cannot save stale display snapshots back into memory, although late operation results may still conservatively invalidate old display metadata.

## Validation / 验证边界

候选测试包：`视控-0.0.1-files-ux-test-signed.apk`，3,735,068 字节（约 3.74 MB），沿用此前测试签名，可覆盖安装。SHA-256：`baed0fa6ace41caf95fe32c08d9319dc2955363464d6f2ddc2b42141bf70f4e7`。

`assembleRelease`、`testDebugUnitTest` 与 `lintRelease` 已通过：**164 个测试，无失败/错误/跳过；Lint 0 错误、12 警告**，未使用资源告警为零。其中目录缓存 28 项、会话/读版本 10 项、路径与删除回退 12 项。已核对签名、归档完整性和对齐、现用助手/许可/原生库 payload，并对真实 R8 产物再次检查 ADB 代理异常声明，避免此前投屏回归。

Regression tests cover directory/TV LRU limits, entry budgets, independent scroll positions, alias matching, mutation invalidation, content-version interleavings, deletion fallback, path-prefix boundaries and device isolation. The Release candidate must also retain the [ADB proxy Throws contract](../tools/check-proxy-throws.py) that fixed the earlier preview regression.

Build/JVM/Lint and static APK checks do not replace on-device verification of the bottom sheet, large fonts, long names, scrolling or real file operations. This candidate's new UI and actual deletion/upload behavior have not been device-accepted in this round.
