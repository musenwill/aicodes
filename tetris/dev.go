// dev 是开发辅助：启动后截图（TETRIS_DUMP）、固定随机种子（TETRIS_SEED）、按时间表
// 注入按键（TETRIS_KEYS）。日常游玩不设置这些变量即可，所有功能都会关闭。
//
// 它与主体只在两处交互：newGame 通过 Seed 取种子；Game 每帧调用 Step(now)、
// 绘制完成后调用 Capture(screen)。按键注入通过替换输入层的按键查询函数实现，
// 输入层与引擎都不知道开发辅助的存在。
package main

import (
	"bytes"
	"fmt"
	"image"
	"image/png"
	"log"
	"os"
	"strconv"
	"strings"
	"time"

	"github.com/hajimehoshi/ebiten/v2"
)

// ===== 常量 =====

const (
	dumpDelay   = 1500 * time.Millisecond // 默认截图时刻：启动后 1.5s
	dumpSettle  = 300 * time.Millisecond  // 最后一次注入按键结束后再等待的时间
	defaultHold = 30 * time.Millisecond   // 未指定持续时间的按键按住时长（约 2 帧）
)

// statsInterval 是 TETRIS_STATS 打印统计的间隔。
const statsInterval = time.Second

// keyNames 是 TETRIS_KEYS 中可用的键名（不区分大小写）。
var keyNames = map[string]ebiten.Key{
	"left": ebiten.KeyLeft, "right": ebiten.KeyRight, "up": ebiten.KeyUp, "down": ebiten.KeyDown,
	"space": ebiten.KeySpace, "enter": ebiten.KeyEnter, "esc": ebiten.KeyEscape, "escape": ebiten.KeyEscape,
	"shift": ebiten.KeyShift, "x": ebiten.KeyX, "z": ebiten.KeyZ, "c": ebiten.KeyC,
	"p": ebiten.KeyP, "r": ebiten.KeyR,
}

// ===== 状态 =====

// keyPress 是一次注入的按键：在 at 时刻按下，持续 hold。
type keyPress struct {
	key      ebiten.Key
	at, hold time.Duration
}

// Dev 是开发辅助状态。未设置任何变量时所有功能关闭；nil 指针也表示未启用。
type Dev struct {
	dumpPath  string
	seed      int64
	fixedSeed bool
	presses   []keyPress
	stats     bool          // TETRIS_STATS：每秒打印 FPS / TPS / 重绘次数
	frames    int           // 自上次统计以来经过的帧数
	draws     int           // 自上次统计以来实际重绘的帧数
	lastStats time.Time     // 上次打印统计的时刻
	start     time.Time     // 首次 Step 的时刻
	now       time.Duration // 自 start 起已流逝的时间
	capture   bool          // 已到截图时刻，等待绘制阶段截图
	done      bool          // 已截图
}

// newDev 通过 env 查询环境变量并构造开发辅助（测试中可注入假的 env）；变量非法时返回错误。
func newDev(env func(string) string) (*Dev, error) {
	d := &Dev{dumpPath: env("TETRIS_DUMP")}
	if s := env("TETRIS_SEED"); s != "" {
		n, err := strconv.ParseInt(s, 10, 64)
		if err != nil {
			return nil, fmt.Errorf("无效的 TETRIS_SEED=%q", s)
		}
		d.seed, d.fixedSeed = n, true
	}
	presses, err := parseKeys(env("TETRIS_KEYS"))
	if err != nil {
		return nil, err
	}
	d.presses = presses
	d.stats = env("TETRIS_STATS") != ""
	return d, nil
}

// parseKeys 解析 TETRIS_KEYS：空白分隔的若干 name@起始毫秒[~持续毫秒]。
func parseKeys(s string) ([]keyPress, error) {
	var out []keyPress
	for _, tok := range strings.Fields(s) {
		spec, holdStr, hasHold := strings.Cut(tok, "~")
		name, atStr, ok := strings.Cut(spec, "@")
		if !ok {
			return nil, fmt.Errorf("无效的 TETRIS_KEYS 项 %q：应形如 p@600 或 left@100~500", tok)
		}
		key, ok := keyNames[strings.ToLower(name)]
		if !ok {
			return nil, fmt.Errorf("TETRIS_KEYS 项 %q：未知键名 %q", tok, name)
		}
		at, err := parseMillis(atStr)
		if err != nil {
			return nil, fmt.Errorf("TETRIS_KEYS 项 %q：%v", tok, err)
		}
		hold := defaultHold
		if hasHold {
			if hold, err = parseMillis(holdStr); err != nil {
				return nil, fmt.Errorf("TETRIS_KEYS 项 %q：持续时间 %v", tok, err)
			}
		}
		out = append(out, keyPress{key: key, at: at, hold: hold})
	}
	return out, nil
}

// parseMillis 把非负整数字符串解析为毫秒时长。
func parseMillis(s string) (time.Duration, error) {
	n, err := strconv.Atoi(s)
	if err != nil || n < 0 {
		return 0, fmt.Errorf("应为非负整数毫秒，got %q", s)
	}
	return time.Duration(n) * time.Millisecond, nil
}

// ===== 挂接点 =====

// Seed 返回固定种子；未设置 TETRIS_SEED 时 ok 为 false。
func (d *Dev) Seed() (seed int64, ok bool) {
	if d == nil {
		return 0, false
	}
	return d.seed, d.fixedSeed
}

// keyHeld 报告此刻是否有注入的按键 k 处于按住状态。
func (d *Dev) keyHeld(k ebiten.Key) bool {
	if d == nil {
		return false
	}
	for _, p := range d.presses {
		if p.key == k && p.at <= d.now && d.now < p.at+p.hold {
			return true
		}
	}
	return false
}

// Step 由 Game 每帧调用：记录当前时刻，到达截图时刻后置截图请求；
// 截图完成后返回 true 表示应退出。启用了 TETRIS_STATS 时每秒打印一次统计，
// drew 表示本帧是否实际重绘。
func (d *Dev) Step(now time.Time, drew bool) bool {
	if d == nil {
		return false
	}
	if d.start.IsZero() {
		d.start = now
	}
	d.now = now.Sub(d.start)
	if d.dumpPath != "" && !d.done && d.now >= d.dumpAt() {
		d.capture = true
	}
	if d.stats {
		d.frames++
		if drew {
			d.draws++
		}
		if now.Sub(d.lastStats) >= statsInterval {
			log.Printf("stats: fps=%.0f tps=%.0f frames=%d draws=%d",
				ebiten.ActualFPS(), ebiten.ActualTPS(), d.frames, d.draws)
			d.frames, d.draws, d.lastStats = 0, 0, now
		}
	}
	return d.done
}

// Capture 由 Game 在绘制完成后调用：有待处理的截图请求时把画面保存为 PNG。
func (d *Dev) Capture(screen *ebiten.Image) {
	if d == nil || !d.capture || d.done {
		return
	}
	if err := dumpScreen(d.dumpPath, screen); err != nil {
		log.Print("截图失败: ", err)
	}
	d.markCaptured()
}

// markCaptured 记录截图已完成，下一帧 Step 返回退出。
func (d *Dev) markCaptured() { d.capture, d.done = false, true }

// dumpAt 返回截图时刻（自启动起）：默认 dumpDelay；若注入按键结束得更晚，
// 则在最后一次注入结束后再等 dumpSettle。不截图时返回 0。
func (d *Dev) dumpAt() time.Duration {
	if d.dumpPath == "" {
		return 0
	}
	at := dumpDelay
	for _, p := range d.presses {
		at = max(at, p.at+p.hold+dumpSettle)
	}
	return at
}

// dumpScreen 把当前画面保存为 PNG（逐像素读取，仅用于低频截图）。
func dumpScreen(path string, screen *ebiten.Image) error {
	img := image.NewNRGBA(image.Rect(0, 0, screenWidth, screenHeight))
	for y := 0; y < screenHeight; y++ {
		for x := 0; x < screenWidth; x++ {
			img.Set(x, y, screen.At(x, y))
		}
	}
	var buf bytes.Buffer
	if err := png.Encode(&buf, img); err != nil {
		return err
	}
	return os.WriteFile(path, buf.Bytes(), 0o644)
}
