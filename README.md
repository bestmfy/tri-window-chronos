# 三时之屋 · 冬日归途

明日发条出品的 PICO Spatial 空间解谜游戏。当前版本为 `1.0-rc.2`，版本代码 `8`。

三间木屋在眼前排开，住着同一棵树的昨天、今天和明天。要是明天的果实已经在你手上，昨天的树还需要长大吗？

本次更新加入雪顶小屋启动图标。空间桌面使用独立的时钟前景、木屋底图和两张距离场贴图，普通桌面使用合成图标。藏馆将控件移至上方，给四间待拼小屋留出完整操作空间。谜题规则与存档格式延续 RC1。

## 第一次玩

让发条小人从左边的昨天走到最右边的明天。通路准备好后，小人会自己走。

- **看一看。** 看向物件，青色光圈和下方的小牌会告诉你正在看什么。轻捏屋顶可以聚焦，设置里可以调回原来的尺寸。
- **拿起来。** 捏住拖动，看到绿色落点再松开。也可以先轻捏选中，金圈会留下来，再轻捏落点。想取消就再捏一下原物。
- **观察另两天。** 越早动手，影响就越远。左前方的紫色保管箱一次能替你保留一件物品。要取出来，捏箱子上方那件物品。
- **试试机关。** 轻捏把手或摇轮。镜子轻捏转向，拖动换位。也可以原地捏住镜子约半秒，松手选中，再轻捏镜座。
- **卡住时。** 「提示」先给观察线索，「看这一步」才指出具体动作。可以收起提示、撤回动作或重来。小人在走时能预留下一步，也可以取消。

## 四片拼图

| 关卡 | 观察重点 |
| --- | --- |
| 果园 · 没有树的果子 | 横枝、门和绳篮如何互相影响 |
| 初雪 · 只下过一场雪 | 水槽通向哪里，哪一天壶里还有水 |
| 齿轮 · 炉火里的齿轮 | 从冰到融水，摇轮、绳索和配重如何带动平台 |
| 日光 · 借一束冬阳 | 金框镜和蓝框镜、光源方向、冰闩和日轮 |

每过一关，带回一间小屋。点「拼图」进入藏馆，将四间小屋拖入对应轮廓，或者轻捏让它自动落位。拼齐后轻捏晶核，展开双层终章《把冬天带回家》。看完终场演出后，可从藏馆回看。

## 拿到屋外玩

托盘和挂钩上共有 11 种玩具。捏住向自己拉，或拖到小屋外松开，右前方的双格展台会接住它。试试果园的木马、初雪的雪景球、齿轮里的陀螺，以及日光里的小棱镜。把提灯点亮，和另一件玩具放在一起，看看会发生什么。玩具不占保管箱。拖回小屋，或在设置中选「收好玩具」。

## 存档与换人

- 同一次运行中，选关可暂时离开谜题，回去时保留布局和撤回记录。重新启动会恢复关卡、收藏、拼图、最佳时间、教学记录与声音偏好，关内道具回到初始位置。
- 四间都已收集、尚未拼齐时，重新进入游戏会先打开藏馆。新版谜题单独存档，从旧篇章只继承静音偏好。主应用和独立试玩版各自保存进度。
- 「重开本关」只重开本关。换人试玩时，可在设置中选择「完全重置」，再选「清空进度并开始」。确认后会清空本篇在当前应用中的进度，无法撤销。

## 构建与验证

需要 Android SDK 35、JDK 17 或 21、Kotlin 2.0、Gradle Wrapper 8.10.2 和 PICO Spatial SDK BOM 6.1.9。目标设备需支持 PICO Spatial 和 arm64-v8a。配置 `ANDROID_HOME` 与 `JAVA_HOME` 后执行以下命令。

```sh
./gradlew --console=plain testDebugUnitTest testPlaytestUnitTest assembleDebug assemblePlaytest assembleRelease
python3 tools/rules_model.py --compare app/build/test-results/testDebugUnitTest
python3 tools/rules_model.py --compare app/build/test-results/testPlaytestUnitTest
```

| 变体 | 应用标识 | 默认生成文件，相对 app/build/outputs/apk |
| --- | --- | --- |
| debug | `com.spaceapp.triwindowchronos` | `debug/app-debug.apk` |
| playtest | `com.spaceapp.triwindowchronos.playtest1216` | `playtest/app-playtest.apk` |
| release | `com.spaceapp.triwindowchronos` | `release/app-release-unsigned.apk` |

debug 和 playtest 默认使用本机开发证书。release 需另签名，仓库不含签名密钥。确认目标和签名一致后，可在项目根目录覆盖安装独立试玩版。

```sh
pico-cli device list
pico-cli app install app/build/outputs/apk/playtest/app-playtest.apk --device "$DEVICE_ID" --replace
pico-cli app launch com.spaceapp.triwindowchronos.playtest1216 --device "$DEVICE_ID" --activity com.spaceapp.triwindowchronos.platform.LaunchActivity
```

[设计与验收说明](DESIGN_WINTER.md) 包含解法、测试覆盖范围和头显复核要点，建议试玩后再读。
