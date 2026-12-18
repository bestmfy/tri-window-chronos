# 三时之屋 · 冬日归途

明日发条出品的 PICO Spatial 空间解谜游戏。当前版本为 `V1.0.0`，版本代码 `14`。

三间木屋在眼前排开，住着同一棵树的昨天、今天和明天。要是明天的果实已经在你手上，昨天的树还需要长大吗？

果园前有可跳过的开场演示，终章四间小屋与前四关全景保持等大。终章提示栏悬在底座前下方，工坊升降梯旁的木板已移除，左上角的冬青盆会在小人到家时开花。沿用冬日归途篇的存档。供评估者使用的[试玩记录表](REVIEW.md)不含主线解法。

## 第一次玩

第一次进入果园时，先看树苗长大、金果进箱和跨天取物。可以随时点「跳过」。在果园里打开「设置 → 回看开场」可以重看，演示不计入用时，也不改动手上的道具。

前四关里，让发条小人从左边的昨天走到最右边的明天。通路准备好后，小人会自己走。

- **看一看。** 看向物件，青色光圈和下方的小牌会告诉你正在看什么。打开「设置」时，小屋留在原位，右侧出现设置卡。在「聚焦小屋」里选一天。点「看全景」即可还原。
- **拿起来。** 捏住拖动，看到绿色落点再松开。也可以先轻捏选中，金圈会留下来，再轻捏落点。想取消就再捏一下原物。
- **观察另两天。** 越早动手，影响就越远。左前方的紫色保管箱一次能替你保留一件物品。要取出来，捏箱子上方那件物品。
- **试试机关。** 把树苗拉出花盆，松手移栽。轻捏也能拔起或种回。轻捏把手或摇轮。装在镜座上的镜子轻捏转向，拖动换位。也可以原地捏住镜子约半秒，松手选中，再轻捏镜座。架上的镜子先轻捏选中，装回镜座后再转向。
- **卡住时。** 「提示」先给观察线索，「看这一步」才指出具体动作。提示栏默认开启，点「收起」后可从顶部「展开提示」。也可以撤回动作或重来。小人在走时能预留下一步，也可以取消。

## 四片拼图

| 关卡 | 观察重点 |
| --- | --- |
| 果园 · 没有树的果子 | 横枝、门和绳篮如何互相影响 |
| 初雪 · 只下过一场雪 | 水槽通向哪里，哪一天壶里还有水 |
| 齿轮 · 炉火里的齿轮 | 从冰到融水，摇轮、绳索和配重如何带动平台 |
| 日光 · 借一束冬阳 | 金框镜和蓝框镜、光源方向、冰闩和日轮 |

每过一关，先收藏一间小屋，再点顶部「下一关」。首次集齐四间后，点「拼出双层钟楼」进入藏馆。按金点数和窗景配对，拖入小屋或轻捏自动落位。拼齐后轻捏晶核，展开双层终章《把冬天带回家》。此时按房间方位探索，送小人回到左上方的家。回家的灯亮起后，留意屋檐和钟楼两侧的烟花。通关后可从藏馆回看整场演出。

## 拿到屋外玩

四个房间共有 11 种玩具。试试把铜铃摆在隔壁窗台，或者放进空绳篮。留意绿色落点和篮子的反应。拿到提灯后，点亮它，再和小棱镜一起摆在右架上。

五关共用一套双格右架。前四关可以摆玩具，所有关卡都能暂放已取下的解谜物件。钟面上的固定镜子和冻住的底座除外。看架沿的日期牌就知道物件来自哪一天。把机关上的物件拿走，机关会失去它的作用。右架上的东西仍受过去的变化影响，只有紫箱能跨天保管。点「设置 → 整理道具」让玩具归位，暂放的物件会回到所属房间的托座。

## 存档与换人

- 轻捏「选关」后，计时和走动暂停，关卡名称出现在小屋上方。选当前关会继续，想从头开始可选「重来」。
- 同一次运行中，切关后返回会保留谜题状态和撤回记录。右架上的物件会回到所属房间的托座。重新启动会恢复关卡、收藏、拼图、最佳时间、教学记录与声音偏好，关内道具回到初始位置。
- 四间都已收集、尚未拼齐时，重新进入游戏会先打开藏馆。新版谜题单独存档，从旧篇章只继承静音偏好。主应用和独立试玩版各自保存进度。
- 点「重来」，再确认关名，只重开本关，保留获得的小屋和纪录。换人试玩时，可在设置中选择「完全重置」，再选「确认清空全部」。确认后会清空本篇在当前应用中的进度，无法撤销。

## 构建与验证

需要 Android SDK 35、JDK 17、Kotlin 2.0、Gradle Wrapper 8.13、Android Gradle Plugin 8.13.2 和 PICO Spatial SDK BOM 6.1.9。目标设备需支持 PICO Spatial 和 arm64-v8a。配置 `ANDROID_HOME` 与 `JAVA_HOME` 后执行以下命令。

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

debug 和 playtest 默认使用本机开发证书。release 生成未签名 APK，参赛版由 PICO VibeLab 云端签名。仓库不含签名密钥。确认目标和签名一致后，可在项目根目录覆盖安装独立试玩版。

```sh
pico-cli device list
pico-cli app install app/build/outputs/apk/playtest/app-playtest.apk --device "$DEVICE_ID" --replace
pico-cli app launch com.spaceapp.triwindowchronos.playtest1216 --device "$DEVICE_ID" --activity com.spaceapp.triwindowchronos.platform.LaunchActivity
```

[设计与验收说明](DESIGN_WINTER.md) 包含解法、测试覆盖范围和头显复核要点，建议试玩后再读。
