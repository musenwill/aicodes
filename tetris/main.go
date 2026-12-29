// tetris 是一个基于 ebiten 的俄罗斯方块小游戏，单人 Marathon 模式：SRS 旋转、7-bag、
// Hold、Ghost、软降/硬降、Extended Placement 锁定、标准计分、15 级。
//
// 操作：← → 移动（按住连发），↓ 软降，空格硬降，↑/X 顺时针旋转，Z 逆时针旋转，
// C/Shift 暂存（Hold），P/Esc 暂停；底部状态栏的 [暂停] / [再来一局] 可随时点击。
// 规则出处见 promote.md。
package main

import (
	"errors"
	"image"
	"log"
	"os"
	"time"

	"github.com/hajimehoshi/ebiten/v2"
	"github.com/hajimehoshi/ebiten/v2/inpututil"
)

const (
	// maxFrame 是单帧推进时间的上限：卡顿后不补帧，避免方块瞬移。
	maxFrame = 100 * time.Millisecond
	// 窗口初始位置（像素，相对屏幕左上角）。
	windowX, windowY = 100, 100
	// 两次重绘的最小间隔：无 vsync 的环境下渲染循环不受限速，由此兜底。
	// 取略小于一个逻辑帧（16.7ms）的值，避免在 60Hz vsync 下因帧间隔抖动而隔帧跳过。
	frameInterval = 15 * time.Millisecond
)

// drawnState 是上次重绘时的画面快照，用于判断画面是否变化。
type drawnState struct {
	rev     uint64 // 引擎状态版本号
	sec     int    // 显示的耗时秒数
	paused  bool
	state   State
	hovered bool // 鼠标是否悬停在按钮上
}

// 按键映射（规格第 10 节）：每个逻辑操作对应一组物理键，任一按下即生效。
var (
	keyLeft    = []ebiten.Key{ebiten.KeyLeft}
	keyRight   = []ebiten.Key{ebiten.KeyRight}
	keySoft    = []ebiten.Key{ebiten.KeyDown}
	keyHard    = []ebiten.Key{ebiten.KeySpace}
	keyCW      = []ebiten.Key{ebiten.KeyUp, ebiten.KeyX}
	keyCCW     = []ebiten.Key{ebiten.KeyZ}
	keyHold    = []ebiten.Key{ebiten.KeyC, ebiten.KeyShift, ebiten.KeyShiftLeft, ebiten.KeyShiftRight}
	keyPause   = []ebiten.Key{ebiten.KeyP, ebiten.KeyEscape}
	keyRestart = []ebiten.Key{ebiten.KeyEnter, ebiten.KeyR}
)

// Game 实现 ebiten.Game：把按键翻译成引擎操作、按帧推进引擎、绘制状态。
type Game struct {
	eng   *Engine
	in    *Input
	fonts *fontSet
	dev   *Dev

	keyHeld func(ebiten.Key) bool // 按键查询：真实键盘叠加开发辅助注入
	cursor  func() (int, int)     // 鼠标位置查询（测试可替换）
	seed    func() int64          // 每局的随机种子

	pending *actions // 生成延迟期间缓存的输入，新方块出现时执行
	paused  bool
	elapsed time.Duration // 本局进行中的累计时间，暂停不计
	last    time.Time     // 上一帧时刻

	drawn      drawnState // 上次重绘时的画面快照
	lastDrawAt time.Time  // 上次重绘时刻
	drew       bool       // 上一帧是否实际重绘（统计用）
}

// ===== 入口 =====

func main() {
	fonts, err := loadFonts()
	if err != nil {
		log.Fatal(err)
	}
	dev, err := newDev(os.Getenv)
	if err != nil {
		log.Fatal(err)
	}

	ebiten.SetWindowTitle("tetris")
	ebiten.SetWindowSize(screenWidth, screenHeight)
	ebiten.SetWindowResizingMode(ebiten.WindowResizingModeDisabled)
	// 显式放到屏幕左上角附近：WSLg 下由 Windows 侧随意摆放，窗口可能落到看不见的位置。
	ebiten.SetWindowPosition(windowX, windowY)
	ebiten.SetScreenClearedEveryFrame(false) // 只在画面变化时重绘，见 Game.Draw

	if err := ebiten.RunGame(newGame(fonts, dev)); err != nil && !errors.Is(err, ebiten.Termination) {
		log.Fatal(err)
	}
}

// newGame 构造游戏：种子取自开发辅助（未设置时每局随机），按键查询为真实键盘
// 叠加开发辅助的注入。
func newGame(fonts *fontSet, dev *Dev) *Game {
	g := &Game{in: &Input{}, fonts: fonts, dev: dev}
	g.keyHeld = func(k ebiten.Key) bool { return ebiten.IsKeyPressed(k) || dev.keyHeld(k) }
	g.cursor = ebiten.CursorPosition
	g.seed = func() int64 {
		if s, ok := dev.Seed(); ok {
			return s
		}
		return time.Now().UnixNano()
	}
	g.restart()
	return g
}

// ===== 游戏状态 =====

// restart 开一局新游戏：重置引擎、输入状态、暂停标记与耗时。
func (g *Game) restart() {
	g.eng = newEngine(g.seed())
	g.in.Reset()
	g.pending = nil
	g.paused = false
	g.elapsed = 0
}

// setPaused 切换暂停；切换时清空按住状态，继续后需重新按键。
func (g *Game) setPaused(p bool) {
	g.paused = p
	g.in.Reset()
	g.pending = nil
}

// ===== ebiten.Game 接口实现 =====

// Update 是每帧入口：计算帧时长 → 窗口守卫 → 鼠标按钮 → 输入与推进。
func (g *Game) Update() error {
	now := time.Now()
	if g.last.IsZero() {
		g.last = now
	}
	dt := min(now.Sub(g.last), maxFrame)
	g.last = now
	g.keepWindowSizeFixed()

	if inpututil.IsMouseButtonJustPressed(ebiten.MouseButtonLeft) {
		x, y := ebiten.CursorPosition()
		g.handleClick(x, y)
	}
	if g.update(dt, now) {
		return ebiten.Termination
	}
	return nil
}

// update 处理一帧：重开 → 暂停切换 → 引擎操作与推进 → 开发辅助。返回是否应退出。
// 只在"进行中且未暂停"时操作与推进引擎，因此暂停与结束后逻辑和耗时都冻结。
// 生成延迟期间没有当前方块，此时的一次性输入先缓存，待新方块出现的同一帧执行。
func (g *Game) update(dt time.Duration, now time.Time) bool {
	a := g.in.Update(g.readButtons(), dt)
	if a.Restart && g.eng.State() != StatePlaying {
		g.restart()
		return g.dev.Step(now, g.drew)
	}
	if a.Pause && g.eng.State() == StatePlaying {
		g.setPaused(!g.paused)
		return g.dev.Step(now, g.drew)
	}
	if !g.paused && g.eng.State() == StatePlaying {
		if g.eng.HasPiece() {
			g.apply(a)
		} else {
			g.buffer(a)
		}
		g.eng.Step(dt)
		if g.eng.HasPiece() && g.pending != nil {
			g.applyOnce(*g.pending)
			g.pending = nil
		}
		g.elapsed += dt
	}
	return g.dev.Step(now, g.drew)
}

// readButtons 把按键查询结果汇总为本帧的逻辑按键快照。
func (g *Game) readButtons() buttons {
	return buttons{
		Left:     g.anyHeld(keyLeft),
		Right:    g.anyHeld(keyRight),
		Soft:     g.anyHeld(keySoft),
		RotCW:    g.anyHeld(keyCW),
		RotCCW:   g.anyHeld(keyCCW),
		HardDrop: g.anyHeld(keyHard),
		Hold:     g.anyHeld(keyHold),
		Pause:    g.anyHeld(keyPause),
		Restart:  g.anyHeld(keyRestart),
	}
}

// anyHeld 报告一组物理键中是否有任一被按住。
func (g *Game) anyHeld(keys []ebiten.Key) bool {
	for _, k := range keys {
		if g.keyHeld(k) {
			return true
		}
	}
	return false
}

// apply 把本帧的操作作用到引擎：软降按住状态实时生效，其余为一次性操作。
func (g *Game) apply(a actions) {
	g.eng.SetSoftDrop(a.Soft)
	g.applyOnce(a)
}

// applyOnce 执行一次性操作：横移、旋转、Hold、硬降。
func (g *Game) applyOnce(a actions) {
	if a.Shift != 0 {
		g.eng.Shift(a.Shift)
	}
	if a.RotCW {
		g.eng.Rotate(true)
	}
	if a.RotCCW {
		g.eng.Rotate(false)
	}
	if a.Hold {
		g.eng.Hold()
	}
	if a.HardDrop {
		g.eng.HardDrop()
	}
}

// buffer 缓存生成延迟期间的一次性输入：同类操作合并（按过即算），横移取最后一次方向；
// 软降按住状态每帧实时传递，无需缓存。
func (g *Game) buffer(a actions) {
	if g.pending == nil {
		g.pending = &actions{}
	}
	p := g.pending
	p.Shift = a.Shift
	p.RotCW = p.RotCW || a.RotCW
	p.RotCCW = p.RotCCW || a.RotCCW
	p.Hold = p.Hold || a.Hold
	p.HardDrop = p.HardDrop || a.HardDrop
}

// handleClick 处理鼠标左键点击：[暂停] 切换暂停，[再来一局] 重开，其余位置无动作。
func (g *Game) handleClick(x, y int) {
	pt := image.Pt(x, y)
	switch {
	case pt.In(pauseBtn):
		if g.eng.State() == StatePlaying {
			g.setPaused(!g.paused)
		}
	case pt.In(restartBtn):
		g.restart()
	}
}

// keepWindowSizeFixed 在窗口大小偏离固定值时立即拉回。
// 尺寸提示（WindowResizingModeDisabled 已设置）在多数平台足以锁死窗口，
// 但 WSLg 的窗口管理器会忽略提示（microsoft/wslg#1223），此守卫兜底。
func (g *Game) keepWindowSizeFixed() {
	if w, h := ebiten.WindowSize(); w != screenWidth || h != screenHeight {
		ebiten.SetWindowSize(screenWidth, screenHeight)
	}
}

// Draw 只在画面变化时重绘（配合 SetScreenClearedEveryFrame(false)）：画面未修改时
// 引擎会跳过提交并把循环节流到 Update 的频率，CPU 占用接近零。
// 两次重绘至少间隔 frameInterval，避免在无 vsync 的环境下重绘快于逻辑帧。
func (g *Game) Draw(screen *ebiten.Image) {
	now := time.Now()
	if g.shouldRedraw(now) {
		g.render(screen)
		g.markDrawnAt(now)
		g.drew = true
	} else {
		g.drew = false
	}
	g.dev.Capture(screen)
}

// render 完整重绘一帧：棋盘与侧栏 → 状态栏 → 覆盖层。
func (g *Game) render(screen *ebiten.Image) {
	g.drawBoard(screen)
	g.drawPanel(screen)
	g.drawStatusBar(screen)
	g.drawOverlay(screen)
}

// ===== 按需重绘 =====

// hovered 报告鼠标当前是否悬停在任一状态栏按钮上（悬停会高亮）。
func (g *Game) hovered() bool {
	x, y := g.cursor()
	pt := image.Pt(x, y)
	return pt.In(pauseBtn) || pt.In(restartBtn)
}

// dirty 比较当前画面与上次重绘时的快照，报告是否有变化。
func (g *Game) dirty() bool {
	return g.eng.Revision() != g.drawn.rev || int(g.elapsed.Seconds()) != g.drawn.sec ||
		g.paused != g.drawn.paused || g.eng.State() != g.drawn.state || g.hovered() != g.drawn.hovered
}

// markDrawnAt 记录"此刻的画面已绘出"。
func (g *Game) markDrawnAt(now time.Time) {
	g.drawn = drawnState{g.eng.Revision(), int(g.elapsed.Seconds()), g.paused, g.eng.State(), g.hovered()}
	g.lastDrawAt = now
}

// shouldRedraw 报告此刻是否应当重绘：画面有变化，且距上次重绘已满 frameInterval。
func (g *Game) shouldRedraw(now time.Time) bool {
	return g.dirty() && now.Sub(g.lastDrawAt) >= frameInterval
}

func (g *Game) Layout(outsideWidth, outsideHeight int) (int, int) {
	return screenWidth, screenHeight
}
