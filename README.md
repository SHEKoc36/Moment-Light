# 灵感胶囊 · Moment Light

[English](README.en.md) · [下载 Android 安装包](https://github.com/SHEKoc36/Moment-Light/releases) · [问题反馈](https://github.com/SHEKoc36/Moment-Light/issues) · [MIT](LICENSE)

把路上想到的一句话记下来，等合适的时候再见到它。灵感胶囊是一款中文界面的本地记录工具，支持 Android 8.0 及以上版本。

## 从一颗胶囊开始

- **行动胶囊**　写下「周六去旧书店」，约定提醒时间。开始行动后可暂停回访，办完再点完成。
- **灵感收藏**　保存一句话或一段构思。它不需要打勾，可以在你设定的频率下再次出现。
- **快速记录**　在「我的偏好」里开启侧边胶囊，或把「记录胶囊 · 开源版」加到手机下拉快捷栏。也可直接在应用内记录。
- **找回记录**　按分类、类型和状态筛选，编辑、改约或批量删除。支持浅色、深色与跟随系统。

## 安装与隐私

从 Releases 下载文件名以 `.apk` 结尾的附件。安装后认准「灵感胶囊 · 开源版」。后续更新请使用同一发布者签名的 APK。与其他包名的版本独立安装，数据不会自动迁移。

- 应用使用本机 SQLite，没有申请互联网权限。项目反馈入口会调用外部浏览器。请勿在公开问题中贴出私人记录。
- 通知用于提醒。悬浮窗与前台服务用于侧边入口。可选的只读日历权限用于识别日程中的节假日。开机广播用于恢复提醒。拒绝可选权限仍可在应用中记录。
- 开源版关闭 Android 自动备份。清除数据或卸载前，请自行保存重要内容。
- 默认关闭联动。仅在安装同签名的配套开源应用 `io.github.shekoc36.infiniteprogress` 后显示联动和电脑同步开关。本次发布只包含灵感胶囊，独立记录不依赖其他应用。

## 从源码构建

使用 Windows、PowerShell 7、JDK 21、Android SDK Platform 35 和 Build Tools 35.0.0。设置 `JAVA_HOME` 与 `ANDROID_HOME` 后在仓库根目录执行下列命令。数据库测试还需要 Python 3。

```powershell
./tests/run-policy-tests.ps1
python -X utf8 tests/verify-migration.py
./build.ps1
./tests/build-standalone-tests.ps1
```

调试包位于 `build/Moment-Light-Debug.apk`。测试包仅在独立的测试应用里创建模拟记录。详见 [自动验证流程](.github/workflows/android.yml)。

自行发布时使用独立的单条目签名库，密钥密码与库密码相同。通过环境变量 `MOMENT_KEYSTORE`、`MOMENT_STORE_PASS` 提供路径和口令，运行 `./build.ps1 -Configuration Release`。妥善保管签名库，切勿提交到仓库。

## 许可证

原创代码采用 [MIT 许可证](LICENSE)。
