# tetris

基于 [ebiten](https://github.com/hajimehoshi/ebiten) 开发的俄罗斯方块小游戏，单人
Marathon 模式，规则以 2009 Tetris Design Guideline 为准（详见 `promote.md`）。

## 玩法

- 棋盘 10 × 20，七种方块按 7-bag 随机出现；拼满整行即消除并得分。
- 操作：`←` `→` 移动（按住连发），`↓` 软降，`空格` 硬降，`↑` 或 `X` 顺时针旋转，
  `Z` 逆时针旋转，`C` 或 `Shift` 暂存（Hold），`P` / `Esc` 暂停。
- 规则：SRS 旋转与踢墙、Hold（每块一次）、Ghost 落点标记、Next 预览 3 块、
  落地 0.5 秒锁定（移动/旋转可重置，上限 15 次）、单/双/三/四连 100/300/500/800
  × 等级、软降每格 1 分、硬降每格 2 分。
- 等级从 1 开始，每消 10 行升 1 级，封顶 15 级；累计消满 150 行通关。
- 方块堆到生成区（Block Out）或整块锁定在可见区之上（Lock Out）即游戏结束。
- 右侧信息栏显示 Hold、Next、分数、行数、等级；底部状态栏显示耗时，以及
  [暂停] / [再来一局] 两个按钮（[再来一局] 任何时候可点；结束后按 `Enter` 或 `R` 也可）。
- 窗口固定 430 × 600，不可拉伸，启动时出现在屏幕左上角附近。
- 每块锁定后有 0.2 秒生成延迟；这段时间内的操作会被缓存，下一块一出现立即执行，
  因此连续按空格、硬降后立刻旋转都不会丢失。

## 构建与运行

```bash
make            # 构建 Linux (WSL) 版本 → dist/tetris-linux-amd64
make windows    # 构建 Windows 版本     → dist/tetris-windows-amd64.exe
make all        # 两个平台一起构建
make test       # 运行单元测试
make run        # 编译并直接运行
make clean      # 清理构建产物
```

编译说明：

- **Linux**：本仓库所在的 WSL2 环境缺少 GL/X11 的 C 开发头文件，因此
  使用 ebiten 的 `purego` 纯 Go 编译模式（运行时 dlopen WSLg 自带的系统库）。
  若已安装编译依赖（Ubuntu/Debian）：
  `sudo apt install libgl1-mesa-dev xorg-dev libasound2-dev`，
  可在 Makefile 中去掉 purego 标签改用普通编译。
- **Windows**：从 Linux 直接交叉编译，产物为 PE32+ GUI 程序，拷贝到 Win11 即可
  双击运行（`-H=windowsgui` 保证不弹控制台窗口）。
- **中文字体**：运行时从系统加载——Linux 用 Noto Sans CJK（文泉驿兜底），
  Windows 用微软雅黑（黑体兜底），无需在仓库中内置字体文件。

## 测试

```bash
make test
```

覆盖：7 种方块 4 个朝向的形状、SRS 两张踢墙表数值与"按顺序取第一个可用偏移"
（188 个可达的转换 × 偏移组合）、移动与碰撞、7-bag 性质与队列补充、生成位置与
Block Out、15 级重力表、软降/硬降计分、Extended Placement 锁定规则（重置、15 次
上限、新低点清零、抬起暂停）与 Lock Out、消行（0~4 行、不相邻多行）与计分、
等级与通关、Hold、Ghost、横移连发状态机、暂停/重开、按键映射、按钮布局与点击、
开发辅助的按键解析与截图时刻。

## 开发辅助

通过环境变量启用，日常游玩不设置即可：

- `TETRIS_DUMP=/path.png`：启动约 1.5 秒后把画面截图保存为 PNG 并自动退出
  （若注入按键更晚，则在最后一次注入后约 0.3 秒截图）。
- `TETRIS_SEED=N`：固定随机种子，配合截图得到确定画面。
- `TETRIS_KEYS=...`：按时间表注入按键，格式 `键名@起始毫秒[~持续毫秒]`，空白分隔。
  键名：`left right up down space enter esc shift x z c p r`。用于自动到达暂停、
  游戏结束画面。
- `TETRIS_STATS=1`：每秒在终端打印一行 `fps / tps / 帧数 / 实际重绘次数`。

```bash
# 进行中画面
TETRIS_SEED=7 TETRIS_KEYS="c@250 space@500 left@800 space@1200" TETRIS_DUMP=/tmp/play.png make run
# 暂停画面
TETRIS_KEYS="p@900" TETRIS_DUMP=/tmp/paused.png make run
# 游戏结束画面：连续硬降把方块堆到顶（硬降间隔需大于 0.2s 的生成延迟）
TETRIS_KEYS="space@200 space@460 space@720 space@980 space@1240 space@1500 space@1760 space@2020 space@2280 space@2540 space@2800 space@3060 space@3320 space@3580 space@3840 space@4100" TETRIS_DUMP=/tmp/over.png make run
```

## 性能

画面只在状态变化时重绘（`SetScreenClearedEveryFrame(false)` + 按需重绘），两次重绘
至少间隔 15ms。WSLg 没有硬件加速，每提交一帧都要经 llvmpipe 软件渲染并由 RDP 推到
Windows 侧，成本主要取决于提交帧数而非绘制内容：静置或低等级时约每秒重绘 1~3 次，
CPU 约 10%（Ebiten 循环自身的开销约 5%）；高等级或按住方向键连发时每帧都变，会升到
一个核以上，这是软件渲染的固有开销，Windows 原生 GPU 环境下不存在此问题。

## 项目结构

```
main.go         入口、Game 结构、ebiten.Game 实现、按键映射、暂停/重开、鼠标按钮
engine.go       规则引擎（纯逻辑，不依赖 ebiten）：矩阵、方块、SRS、7-bag、生成、
                移动、锁定、消行、计分、等级、结束判定
input.go        键盘输入状态机（纯逻辑）：单发按键识别与横移连发
render.go       绘制：棋盘、侧栏、状态栏、按钮、覆盖层；字体加载
dev.go          开发辅助：截图、固定种子、按键注入
main_test.go    引擎与 Game 的单元测试
input_test.go   输入状态机的单元测试
dev_test.go     开发辅助的单元测试
promote.md      需求与规格
Makefile        构建脚本（Linux / Windows 双平台）
.gitignore      忽略构建产物
dist/           构建产物输出目录
```
