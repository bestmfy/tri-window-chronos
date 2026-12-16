# 三时之屋 · Tri-Window Chronos

明日发条 · PICO Spatial 空间解谜游戏 · 1.0-preview.1

摘下明天的金果，藏进时空保管箱，再回到昨天拔掉幼苗。树从未长大，果实却还在。三座微缩木屋同时呈现昨天、今天和明天，你能用这颗果实帮发条小人走出时间吗？

## 第一次进入

从左侧的昨天开始。捏住蓝圈里的木板，拖到河上的绿圈松开，看看另外两座小屋发生了什么。

- 轻捏其他小屋或选择底部日期，切换到那一天。
- 捏住物件拖动，松开放下。改动会向未来传递。
- 前方的时空保管箱能留住一件物品。把它拖到另一间小屋，试试哪些改变能被保留。
- 需要帮助时点「提示」。完成这一步后，提示自动收起。
- 从「设置」调整声音、舞台尺寸和聚焦倍率，或重新开始本关。

四间主线小屋各有一条时间规则。收集小屋后进入藏馆，拼好四间小屋开启终章。进度记录已收藏和已拼好的小屋、当前关卡、最佳时间和声音设置。重新启动会从当前关卡的初始布局开始。

## 构建与测试

本项目使用 Kotlin、PICO Spatial SDK BOM 6.1.9、Android SDK 35、JDK 17 或 21，以及仓库内的 Gradle Wrapper。设置 ANDROID_HOME 与 JAVA_HOME 后在项目根目录运行以下命令。

```sh
./gradlew --console=plain testDebugUnitTest assembleDebug
```

构建产物位于 `app/build/outputs/apk/debug/app-debug.apk`。应用标识为 `com.spaceapp.triwindowchronos`，版本号为 1.0-preview.1，版本代码为 2。目标设备需要支持 PICO Spatial 运行环境和 arm64-v8a。普通手机无法展示三维舞台。

```sh
adb devices -l
adb -s <device-id> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <device-id> shell am start -n com.spaceapp.triwindowchronos/.platform.LaunchActivity
```

## 本版验证范围

- 主线四关穷举可达的物件状态，检查通路、最短解及提示能否引导恢复。终章使用 1,000 组可复现的随机操作序列。
- 单元测试覆盖开场引导、果实与保管箱的因果关系、交互区域、存档和音效。模型和音乐随应用打包。
- 真机首次上手、手势容错、视觉遮挡、音乐音量和连续 30 分钟运行需要独立验收。当前为内部试玩版。

## 代码入口

| 文件 | 作用 |
| --- | --- |
| `RelayEngine.kt` | 时间传播、道具变化、关卡、提示与通关判定 |
| `PlayGuide.kt` | 根据玩家当前动作决定引导内容 |
| `ChronosSession.kt` | 关卡进度、计时、收藏与藏馆状态 |
| `content/ChronosStageWindow.kt` | 空间窗口、提示、工具栏、设置和音乐 |
| `content/ChronosStageScene.kt` | 三天的微缩木屋、保管箱和手势反馈 |
| `content/StageGeometry.kt` | 坐标换算、触控范围、吸附与落点 |
| `content/RoomGalleryScene.kt` | 收藏小屋的空间拼图 |
