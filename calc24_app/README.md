# calc24_app

24 点安卓 App：随机出题或手动输入 4 个数，点 [查看答案] 给出全部解法。App 内不实现算法，启动时查一张由 [`../calc24`](../calc24/) 预生成的完整答案表。

行为定义（界面、交互、时序、生命周期）见 [`promote.md`](promote.md)。

## 一键构建

```bash
make apk          # 跑单元测试 → 生成签名密钥（首次）→ 构建签名 release APK 到 dist/
make test         # 只跑单元测试（含 Robolectric 界面测试）
make debug        # 构建 debug APK 到 dist/
make install      # 构建并 adb install 到已连接的手机
make icon         # 重新生成启动图标（tools/IconGen.java）
make golden       # 用 ../calc24 重新生成答案表 app/src/main/assets/solutions.txt
```

产物：`dist/calc24-<版本号>.apk`，可直接安装。

### 环境

- JDK 17 或更新（`make` 自动从 `java` 的位置推导 `JAVA_HOME`，也可显式指定）。
- Android SDK：platform-tools、platforms android-37.2、build-tools 36.0.0。
  通过 `ANDROID_HOME` / `ANDROID_SDK_ROOT` 或 `local.properties` 里的 `sdk.dir` 定位。只装命令行工具也可以：

  ```bash
  sdkmanager "platform-tools" "platforms;android-37.2" "build-tools;36.0.0"
  ```

- Gradle 不用单独安装，用工程自带的 `./gradlew`（wrapper）。
- 依赖从阿里云镜像拉取（`settings.gradle.kts`），国内网络可用；换回官方仓库只需把镜像地址换成 `google()` / `mavenCentral()`。

### 签名

首次 `make apk` 会自动生成 `keystore/release.jks` 和 `keystore.properties`（随机密码，都已 git-ignore）。**妥善备份**：已安装或已上架的 App 只能用这把密钥签名升级，丢了就只能卸载重装。

## 安装到手机

把 `dist/calc24-*.apk` 传到手机（微信文件传输助手、网盘、`adb push` 都行），点开安装。小米手机需要允许"安装未知来源应用"，"纯净模式"拦截时选继续安装。

用 Android Studio 开发时直接打开本目录即可，Run 到连着的手机。

## 工程结构

```
calc24_app/
├── promote.md                 行为定义文档
├── Makefile                   一键构建入口
├── app/
│   ├── build.gradle.kts       applicationId io.github.musenwill.calc24，minSdk 24，targetSdk 36
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml        无任何权限
│       │   ├── assets/solutions.txt       答案表（make golden 生成，勿手改）
│       │   ├── res/                       图标、主题、文案
│       │   └── java/io/github/musenwill/calc24/
│       │       ├── AnswerTable.kt         答案表加载、校验、查表
│       │       ├── GameViewModel.kt       状态与全部状态转换
│       │       ├── MainActivity.kt        加载答案表、承载界面、错误页
│       │       └── ui/                    App.kt（界面）Theme.kt Icons.kt
│       └── test/
│           ├── AnswerTableTest.kt         答案表解析与校验
│           ├── GameViewModelTest.kt       状态转换总表逐条断言
│           └── AppTest.kt                 Robolectric 真实渲染界面并驱动，输出截图
├── tools/
│   ├── IconGen.java           启动图标生成器
│   └── make-keystore.sh       首次构建生成签名密钥
├── store/icon-512.png         商店用图标
└── gradle/                    wrapper 与版本目录
```

## 测试

- `AnswerTableTest`：解析三条规则、1820 个键、顺序无关查表、各种坏格式的拒绝。
- `GameViewModelTest`：`promote.md` 第 7 节状态转换表逐条断言，随机题不重复、覆盖 1–13，进程回收后恢复。
- `AppTest`（Robolectric）：真实渲染界面并像用户一样点击：题面与按钮、查看答案、无解态、面板退出恢复原状、键盘满 4 忽略、小屏大字体、深色模式、矮窗口。截图输出到 `app/build/reports/screenshots/`。

真机手工验收清单见 `promote.md` 8.2。
