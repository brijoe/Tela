# Xiaomi IR Home correction / 小米红外主页键修正

## Confirmed defect / 已确认问题

The original `Xiaomi_TV.ir` entry labels both Home and OK with waveforms that decode to the same ten-symbol command. Small microsecond differences in captured timings do not make them different buttons.

原码表主页与确认键归一化后均为 `2,0,1,2,0,0,3,1,0,3`（`0x860d3`）。UI发送的枚举是HOME，但码表实际等同OK，属于数据错误。

## Independent capture / 独立抓取依据

- Database: Flipper-IRDB, CC0-1.0.
- Pinned capture: https://github.com/Lucaslhm/Flipper-IRDB/blob/d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d/Streaming_Devices/Xiaomi/Xiaomi_MiBox1.ir
- SHA-256 of that source file: `ed5a265eb2a9a3ece618534826ec57a70b93e3a14c5d0b0c09b19c60c4944261`.

The box capture is not assumed compatible merely because it is Xiaomi. Its power, OK, all four directions, both volume keys, Back and Menu decode to the same signatures as the TV profile already used by Tela. Its seven repeated Home frames all carry a distinct signature:

| Key | Ten pulse-distance symbols | Signature |
| --- | --- | --- |
| Home | 2,0,1,2,0,0,2,0,1,2 | `0x86086` |
| OK | 2,0,1,2,0,0,3,1,0,3 | `0x860d3` |

The correction uses the third complete Home frame from that independent capture, without inventing a new timing sequence. Other key waveforms and the 38kHz carrier are unchanged. It remains an offline IR operation and does not silently fall back to an ADB HOME command.

此次采用独立抓取的第三个完整HOME帧；其他键、38kHz载波和离线模式保持不变。回归测试检查HOME/OK黄金签名、所有键编码唯一性、时序长度及返回数组隔离。

## Validation limit / 验证边界

Source-level encoding correctness is established by matching the capture family and repeated frames. The physical effect on a particular TV still requires an actual pointed-phone IR test. This is not a claim of universal Xiaomi-model compatibility.

确认了源码/波形问题，不把ADB的主页命令成功当成红外实测成功。具体电视仍需将手机红外口对准后按键核验。

## Version reset / 版本重置

At the project owner's request, initial version numbering is now `versionName = 0.0.1`, `versionCode = 1`. Previous local candidates used higher version codes, so an ordinary installer will treat this as a downgrade. The app id and existing test signer are retained; no automatic uninstall, data wipe or key rotation is performed.
