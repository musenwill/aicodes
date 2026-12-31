# pedesis_app

pedesis（布朗运动）：一块纯白屏幕。用手指画一个圈，圈够大就出现一个红球，永远在圈里弹来弹去，碰壁有钢珠撞钢板的声音。清屏按钮在左下角。不做别的。

行为定义（画面、交互、时序、物理、声音、生命周期）见 [`promote.md`](promote.md)。

## 一键构建

```bash
make apk          # 跑单元测试 → 生成签名密钥（首次）→ 构建签名 release APK 到 dist/
make test         # 只跑单元测试（含 Robolectric 界面测试，约 2 分钟）
make debug        # 构建 debug APK 到 dist/
make install      # 构建并 adb install 到已连接的手机
make icon         # 重新生成启动图标（tools/IconGen.java）
make sound        # 重新合成撞击声（tools/make-sound.py）
make frames       # 跑测试并把渲染出的截图收集到 docs/frames/
```

产物：`dist/pedesis-<版本号>.apk`，可直接安装。

### 环境

- JDK 17 或更新（`make` 自动从 `java` 的位置推导 `JAVA_HOME`，也可显式指定）。
- Android SDK：platform-tools、platforms android-37.2、build-tools 36.0.0。
  通过 `ANDROID_HOME` / `ANDROID_SDK_ROOT` 或 `local.properties` 里的 `sdk.dir` 定位。只装命令行工具也可以：

  ```bash
  sdkmanager "platform-tools" "platforms;android-37.2" "build-tools;36.0.0"
  ```

- Gradle 不用单独安装，用工程自带的 `./gradlew`（wrapper）。
- 依赖从阿里云镜像拉取（`settings.gradle.kts`），Robolectric 运行时下载的 Android 系统库也走同一镜像（`app/build.gradle.kts`）；换回官方仓库只需把镜像地址换成 `google()` / `mavenCentral()`。首次跑测试会下载两份 Android 系统库（API 36 和 API 24，各约 100MB），之后走本地缓存。
- 重新合成声音需要 `python3`（标准库即可）；生成的 `res/raw/hit_*.wav` 已在工程里，不装 Python 也能构建。

### 签名

首次 `make apk` 会自动生成 `keystore/release.jks` 和 `keystore.properties`（随机密码，都已 git-ignore）。**妥善备份**：已安装或已上架的 App 只能用这把密钥签名升级，丢了就只能卸载重装。

## 安装到手机

把 `dist/pedesis-*.apk` 传到手机（微信文件传输助手、网盘、`adb push` 都行），点开安装。小米手机需要允许"安装未知来源应用"，"纯净模式"拦截时选继续安装。

用 Android Studio 开发时直接打开本目录即可，Run 到连着的手机。

## 工程结构

```
pedesis_app/
├── promote.md                 行为定义文档（含真机验收口径）
├── Makefile                   一键构建入口
├── docs/
│   ├── proportions.png        各对象在参考屏上的大小比例（Proportions.java 生成）
│   └── frames/                测试渲染出的截图（make frames 生成）
├── app/
│   ├── build.gradle.kts       applicationId io.github.musenwill.pedesis，minSdk 24，targetSdk 36
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml        无任何权限；竖屏；API 33+ 返回键走 dispatcher
│       │   ├── res/
│       │   │   ├── raw/hit_1..3.wav       撞击声三个变体（make sound 生成，勿手改）
│       │   │   └── ...                    图标、主题（v28/v29/v30 的刘海与深色模式设置）
│       │   └── java/io/github/musenwill/pedesis/
│       │       ├── MainActivity.kt        全屏沉浸、常亮、返回无效、离开前台即清屏
│       │       ├── BallView.kt            画布：只做 MotionEvent 翻译、路径缓存、绘制（不含逻辑）
│       │       ├── ClearButton.kt         清屏圆钮
│       │       ├── HitSound.kt            撞击声的 SoundPool 实现（接口在 core）
│       │       └── core/                  纯 Kotlin，不依赖 Android；全部逻辑，单元测试只跑 JVM
│       │           ├── Session.kt        UI 可做的一切：指针规则、帧时序、判定调度、发声/清屏副作用
│       │           ├── HitSound.kt       撞击声接口
│       │           ├── Model.kt          状态机、物理推进、淡出、"显示中的线"
│       │           ├── Params.kt Polyline.kt StrokeSmoother.kt     参数（dp→px）、折线、笔迹平滑
│       │           ├── SegmentIndex.kt                             线段最邻近查询（解析距离/法线）
│       │           ├── Regions.kt                                 栅格化、漫水找区域、距离变换
│       │           ├── Judge.kt                                   抬笔判定：补桥、找合格区域、最远点
│       │           ├── History.kt                                 最近 256 次碰撞记录（环形数组，最新在前）：所有碰撞规则的唯一输入
│       │           ├── Rule.kt                                    碰撞规则的策略接口与五条规则：通道、角尖、两种级联、镜面反射
│       │           └── Physics.kt                                 子步推进、射线求交、按规则列表判定每次接触并执行规则要求的动作
│       └── test/
│           ├── core/                         T.kt 参考参数 + 11 个测试类（含对照实验与基准）
│           ├── CollisionRulesTest.kt        碰撞规则的极端场景：尖角、窄通道、短线段圆弧掠射；引擎里的碰撞记录（JVM）
│           ├── HistoryTest.kt RuleTest.kt   碰撞记录数组；五条规则在手工构造的记录上的触发条件（JVM）
│           ├── SessionTest.kt                逻辑层入口：指针、帧时序、判定调度、副作用（JVM）
│           ├── AppTest.kt                    Robolectric 在 API 36 / API 24 上真实驱动界面
│           └── AppFramesTest.kt              Robolectric 渲染真实 View 层次为 PNG
├── tools/
│   ├── IconGen.java           启动图标生成器
│   ├── make-sound.py          撞击声合成器
│   └── make-keystore.sh       首次构建生成签名密钥
├── store/icon-512.png         商店用图标
└── gradle/                    wrapper 与版本目录
```

## 测试

`make test` 共 156 个用例，全部自动运行。其中 125 个是纯 JVM 单元测试（不需要 Android 运行时），覆盖全部逻辑；31 个是 Robolectric 集成测试，只验证 Android 层的胶水：

- **core / Session（19）**，`promote.md` 10.1 第 32～37 条：指针规则（哪根手指画、工具类型、抬起/取消、判定中与运行中忽略）；判定在 executor 上排队、经 deliver 回投、清屏作废；帧时序（何时需要帧、首帧不跳、时钟倒退不动、停后再起不跳、淡出期间持续）；发声与清屏/离开前台/释放的副作用；dp→px 换算。
- **core / CollisionRulesTest（12）**，`promote.md` 10.1 第 25～31、43～44 条：射线求交的接触点、法线、反射速度与解析解误差 < 10⁻⁹；30° 尖角对称入射由规则 1 一次解析出栈（6 次镜面反射合成一次事件，出射恰为 −v，位置在内切点）；非对称入射以逐次反射走完且次数 ≤ ⌈180°/α⌉、出射等于交替反射的解析结果；宽 2r + 0.01dp 的通道每子步 350 次折返全部走逐次反射、四条规则都不触发；宽恰为 2r 的通道触发规则 4、沿中心线以 v0 滑行且只有 1 个事件；0.001° 掠射由 0.019px 小段拼成的圆弧触发规则 3、静默滑行 100 多像素到第三面墙前结束并镜面反射；性能报告；引擎里保留的碰撞记录（通道折返 2475 次后恰好 256 条、角尖的一条记录、掠过端点圆头的假接触）；在规则列表前插入一条规则后每次接触都经过它，空规则列表可构造。
- **core / HistoryTest（14）**，`promote.md` 10.1 第 38～40 条：记录数组最新在前、容量 256、位移只对真实接触计算、10° 内的墙合并且最深者在前；级联是最近 3 次真实接触的滑动窗口，假接触跳过，自由移动打断，窗口外的墙不参与，没触到墙的接触不构成级联。
- **core / RuleTest（8）**，`promote.md` 10.1 第 41～42 条：五条规则在手工构造的记录上的触发条件与判定顺序；规则 2 以最新接触所在墙和另一面墙做交替反射，出射等于解析结果。
- **core 其余（72，含 `Params.fromScreen` 的 dp→px 换算）**，`promote.md` 10.1：笔迹平滑；线段索引的解析距离与法线；栅格区域与 1 像素参考答案的对照；补桥、8 字、U 形；3d ± 2 像素的合格边界；出生点与暴力搜索一致；方向均匀；水平/斜/弧/圆头/尖角墙的反射精度 < 10⁻⁶；圆形区域 1000 次碰撞；随机手绘笔迹 30 分钟模拟不穿墙不停滞、兜底 0 次；60/90/120Hz 子步逐点一致；50ms 限频；状态转换表逐行。
- **性能基准**（报告，不作门槛，输出到 `app/build/reports/benchmark.txt` 和 `collision-benchmark.txt`）：1080×2400 画布，1000 / 5000 / 30000 段笔迹的判定耗时，物理每模拟 1 秒的耗时，单次射线求交耗时，350 次折返子步的耗时。
- **AppTest / AppMinSdkTest（28）**，Robolectric 在 API 36 和 API 24 上各跑一遍 14 个场景：常亮标志、布局尺寸、真实触摸画圈出球、开口淡出、清屏、起点在圆钮上不画线、返回无效、离开前台清空、发声接口调用、判定结果回来后没有新触摸画布也自己申请重绘（出球与淡出各一次）。
- **AppFramesTest（3）**：把真实 View 层次渲染成 PNG（`app/build/reports/frames/app-*.png`），按像素核对线宽、球径、圆钮位置和颜色、淡出透明度、层叠关系。

真机手工验收清单见下文。

## 真机验收清单

本机没有手机，以下是自动化测试覆盖不到的项。按 `promote.md` 10.3：

1. **打孔屏 + 手势导航**：整屏纯白，白底延伸到打孔区；状态栏、导航栏不可见。
2. **刘海屏**同上。再加一台**三键导航**的手机：导航栏隐藏，白底延伸到底边。
3. **60Hz 与 120Hz** 各一台：小球速度看起来一样，运动流畅无卡顿。
4. **系统深色模式**开着：背景仍是纯白。
5. 画一个**带小缺口的圈**（缺口不超过约 2.5mm）：成功，缺口处多出一条短线。
6. 画一个**开口的圈**：消失，可立刻再画。
7. 画 **8 字**：球出现在较大的那个圈里。
8. 画一个内宽约 **2.5cm 的小圈**：消失；内宽约 **3.5cm 的圈**：成功。
9. **画到屏幕左右边缘**：App 不退出。若系统截走了这次触摸（返回手势），正在画的这一笔按抬笔处理，不会卡住。
10. **从屏幕最底边起画**：可能触发主页手势（系统限制，见下）。
11. 画**多边形、星形**等尖角多的区域：球在尖角处来回折返后能出来，不卡住、不穿墙。
12. **声音**：每次碰撞有金属撞击声；尖角处不会噼啪响成一片；音量跟随媒体音量；静音时按系统规则。音色、长短、音量大小都请给出感受，`tools/make-sound.py` 里的参数可以调。
13. **按圆钮**：清屏；画线中用另一根手指按圆钮：清屏。
14. 按电源键**熄屏再亮屏**：白屏。
15. **Home、最近任务**回来：白屏。
16. **返回键 / 返回手势**：没有效果，小球继续。
17. 小球运行中**放置 10 分钟**：屏幕不熄灭，小球不停。
18. **省电模式**开着：记录实际表现。

## 系统限制与说明

- **底部主页手势**：Android 不允许任何 App 排除屏幕底部的主页手势区。手指从屏幕最底边起画可能触发回到桌面。左右两侧各 24dp 已向系统申请不响应返回手势（系统不保证全部满足），中间区域不受影响。
- **启动画面**：Android 12 及以上，系统会在冷启动时显示带应用图标和名字的启动画面，App 无法去除或修改，只持续不到一秒。
- **省电模式**：部分厂商的省电模式会限制屏幕常亮或降低刷新率，App 不做特殊处理。
- **封缝边界**：笔迹缺口两端圆头之间的缝隙 ≤ 4 像素（约 0.26mm）会被视为封合，≥ 5 像素视为开口；补桥阈值 24dp 远大于此，实际只有画得很轻的交叉点才受影响。
- **分屏、小窗**：App 在可见期间不清屏，球继续运行；被完全盖住（如全屏来电）则清空。
- **手势导航的临时系统栏**：从边缘滑出状态栏/导航栏后，系统几秒后自动再隐藏，App 重新获得焦点时也会再隐藏一次。
- **权限**：App 自身不申请任何权限，不联网，不读写文件。androidx.core 库会在清单里自动声明一个只有本 App 自己能用的签名级权限（`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`）和一个只响应系统性能分析广播的接收器（`profileinstaller`），两者都是该库的固定行为，用户不可见，不涉及数据。
