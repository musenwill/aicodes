// engine 是俄罗斯方块的规则引擎（纯逻辑）：矩阵、方块、SRS 旋转、7-bag、生成、
// 移动、锁定、消行、计分、等级与结束判定。
//
// 本文件不 import 任何 ebiten 包，也不读环境变量：时间通过 Step(dt) 传入，
// 随机源通过 NewEngine 注入，所有规则都可以在无窗口环境下单测。
// 规则出处为 2009 Tetris Design Guideline（下称"规范"），章节号见 promote.md。
package main

import (
	"math"
	"math/rand"
	"time"
)

// ===== 棋盘与坐标 =====

// 矩阵 10 列 × 40 行：下部 20 行为可见区，上部 20 行为隐藏缓冲区（规范 §10）。
// 坐标以矩阵左上角为原点，x 向右、y 向下递增；y >= skyY 的行为可见区。
// 规范的"第 r 行"对应这里 y = rows - r。
const (
	cols = 10
	rows = 40
	skyY = rows - 20 // 可见区首行
)

// Kind 是七种四格方块的种类。
type Kind int

const (
	I Kind = iota
	O
	T
	S
	Z
	J
	L
	kindCount
)

var kindNames = [...]string{"I", "O", "T", "S", "Z", "J", "L"}

func (k Kind) String() string { return kindNames[k] }

// pos 是矩阵中的一个格子坐标。
type pos struct{ x, y int }

// piece 是场上的一个方块：种类、朝向（0 为生成朝向，1 为顺时针转 90°，
// 2、3 依次）以及包围盒左上角在矩阵中的位置。
type piece struct {
	kind Kind
	rot  int
	x, y int
}

// moved 返回平移 (dx, dy) 后的副本。
func (p piece) moved(dx, dy int) piece {
	p.x += dx
	p.y += dy
	return p
}

// cells 返回方块四个格子在矩阵中的绝对坐标。
func (p piece) cells() [4]pos {
	var out [4]pos
	for i, c := range shapes[p.kind][p.rot] {
		out[i] = pos{p.x + c.x, p.y + c.y}
	}
	return out
}

// ===== 形状 =====

// spawnShapes 是各方块生成朝向下的格子集合（相对包围盒左上角，规范 §3.4）；
// 其余三个朝向由顺时针旋转 (x, y) → (n-1-y, x) 生成。
var spawnShapes = [kindCount][4]pos{
	I: {{0, 1}, {1, 1}, {2, 1}, {3, 1}},
	O: {{0, 0}, {1, 0}, {0, 1}, {1, 1}},
	T: {{1, 0}, {0, 1}, {1, 1}, {2, 1}},
	S: {{1, 0}, {2, 0}, {0, 1}, {1, 1}},
	Z: {{0, 0}, {1, 0}, {1, 1}, {2, 1}},
	J: {{0, 0}, {0, 1}, {1, 1}, {2, 1}},
	L: {{2, 0}, {0, 1}, {1, 1}, {2, 1}},
}

// boxSizes 是各方块包围盒的边长：I 为 4，O 为 2，其余为 3。
var boxSizes = [kindCount]int{I: 4, O: 2, T: 3, S: 3, Z: 3, J: 3, L: 3}

// shapes[kind][rot] 是该方块在该朝向下的四个格子（相对包围盒左上角）。
var shapes = buildShapes()

// buildShapes 由生成朝向逐次顺时针旋转，生成全部方块的全部朝向。
func buildShapes() [kindCount][4][4]pos {
	var out [kindCount][4][4]pos
	for k := Kind(0); k < kindCount; k++ {
		n := boxSizes[k]
		out[k][0] = spawnShapes[k]
		for rot := 1; rot < 4; rot++ {
			for i, c := range out[k][rot-1] {
				out[k][rot][i] = pos{n - 1 - c.y, c.x}
			}
		}
	}
	return out
}

// boxSize 返回方块包围盒的边长。
func boxSize(k Kind) int { return boxSizes[k] }

// ===== 矩阵与碰撞 =====

// matrix 是 10×40 的棋盘：0 为空，1~7 为已锁定方块的种类（Kind + 1）。
type matrix [rows][cols]int

// fits 判断方块放在当前位置是否合法：四个格子都在矩阵内且未被占用。
func (m *matrix) fits(p piece) bool {
	for _, c := range p.cells() {
		if c.x < 0 || c.x >= cols || c.y < 0 || c.y >= rows || m[c.y][c.x] != 0 {
			return false
		}
	}
	return true
}

// shifted 尝试把方块平移 (dx, dy)：合法则返回新位置与 true，否则返回原方块与 false。
func (m *matrix) shifted(p piece, dx, dy int) (piece, bool) {
	q := p.moved(dx, dy)
	if !m.fits(q) {
		return p, false
	}
	return q, true
}

// ===== SRS 旋转（规范 §5.3、附录 A）=====

// 踢墙偏移按规格的约定记录：(x, y) 分别以向右、向上为正；映射到矩阵坐标时 y 取反。
// 两张表都以转换下标 kickIndex(from, cw) 索引，每项是该转换下依次尝试的 5 个偏移。

var kicksJLSTZ = [8][5]pos{
	0: {{0, 0}, {-1, 0}, {-1, 1}, {0, -2}, {-1, -2}}, // 0→R
	1: {{0, 0}, {1, 0}, {1, 1}, {0, -2}, {1, -2}},    // 0→L
	2: {{0, 0}, {1, 0}, {1, -1}, {0, 2}, {1, 2}},     // R→2
	3: {{0, 0}, {1, 0}, {1, -1}, {0, 2}, {1, 2}},     // R→0
	4: {{0, 0}, {1, 0}, {1, 1}, {0, -2}, {1, -2}},    // 2→L
	5: {{0, 0}, {-1, 0}, {-1, 1}, {0, -2}, {-1, -2}}, // 2→R
	6: {{0, 0}, {-1, 0}, {-1, -1}, {0, 2}, {-1, 2}},  // L→0
	7: {{0, 0}, {-1, 0}, {-1, -1}, {0, 2}, {-1, 2}},  // L→2
}

var kicksI = [8][5]pos{
	0: {{0, 0}, {-2, 0}, {1, 0}, {-2, -1}, {1, 2}}, // 0→R
	1: {{0, 0}, {-1, 0}, {2, 0}, {-1, 2}, {2, -1}}, // 0→L
	2: {{0, 0}, {-1, 0}, {2, 0}, {-1, 2}, {2, -1}}, // R→2
	3: {{0, 0}, {2, 0}, {-1, 0}, {2, 1}, {-1, -2}}, // R→0
	4: {{0, 0}, {2, 0}, {-1, 0}, {2, 1}, {-1, -2}}, // 2→L
	5: {{0, 0}, {1, 0}, {-2, 0}, {1, -2}, {-2, 1}}, // 2→R
	6: {{0, 0}, {1, 0}, {-2, 0}, {1, -2}, {-2, 1}}, // L→0
	7: {{0, 0}, {-2, 0}, {1, 0}, {-2, -1}, {1, 2}}, // L→2
}

// kickIndex 把转换（起始朝向与方向）映射为踢墙表下标：from*2 + (顺时针 ? 0 : 1)。
func kickIndex(from int, cw bool) int {
	if cw {
		return from * 2
	}
	return from*2 + 1
}

// kickTable 返回方块适用的踢墙表：I 独占一张，J/L/S/T/Z 共用一张。
func kickTable(k Kind) *[8][5]pos {
	if k == I {
		return &kicksI
	}
	return &kicksJLSTZ
}

// kickTests 返回 from→to 转换下依次尝试的 5 个偏移（x 右正、y 上正）。
func kickTests(k Kind, from, to int) [5]pos {
	cw := to == (from+1)%4
	if !cw && to != (from+3)%4 {
		panic("非法的旋转换: " + k.String())
	}
	return (*kickTable(k))[kickIndex(from, cw)]
}

// kickCandidates 返回旋转后的全部候选位置，按尝试顺序排列。
// O 不旋转，只返回自身。
func kickCandidates(p piece, cw bool) []piece {
	if p.kind == O {
		return []piece{p}
	}
	to := (p.rot + 1) % 4
	if !cw {
		to = (p.rot + 3) % 4
	}
	tests := (*kickTable(p.kind))[kickIndex(p.rot, cw)]
	out := make([]piece, 0, len(tests))
	for _, o := range tests {
		q := p
		q.rot = to
		q.x += o.x
		q.y -= o.y
		out = append(out, q)
	}
	return out
}

// rotated 尝试旋转方块：按 SRS 顺序取第一个合法的候选位置；全部碰撞则返回原方块
// 与 false。O 旋转不改变形状与位置，返回原方块与 false。
func (m *matrix) rotated(p piece, cw bool) (piece, bool) {
	if p.kind == O {
		return p, false
	}
	for _, q := range kickCandidates(p, cw) {
		if m.fits(q) {
			return q, true
		}
	}
	return p, false
}

// ===== 引擎状态 =====

// State 是一局游戏的状态。
type State int

const (
	StatePlaying   State = iota // 进行中（含生成延迟）
	StateOver                   // 游戏结束：Block Out 或 Lock Out
	StateCompleted              // 通关：完成 15 级
)

// 规则常量（出处见各条注释）。
const (
	nextCount     = 3                        // Next 面板显示的块数（规格第 5 条）
	genDelay      = 200 * time.Millisecond   // 生成延迟（规范 A1.2.1）
	lockDelay     = 500 * time.Millisecond   // 锁定延迟（规范 §5.7）
	maxMoves      = 15                       // Extended Placement 的移动/旋转重置上限（规范 §5.7）
	maxLevel      = 15                       // 最高等级（规范 §6）
	linesPerLevel = 10                       // 固定目标制：每级 10 行（规范 §6）
	goalLines     = maxLevel * linesPerLevel // 通关所需总行数（规范 §12.1）
)

// Engine 是一局游戏：棋盘、队列、当前方块与计分。时间只通过 Step 流入，
// 随机源只通过 newEngine 注入。
type Engine struct {
	grid  matrix
	rand  *rand.Rand
	queue []Kind // 待出方块，始终不少于 nextCount 块

	hold     Kind
	hasHold  bool
	holdUsed bool // 两次锁定之间只能 Hold 一次（规范 §5.6）

	cur       piece
	active    bool          // false 表示处于生成延迟，无当前方块
	delay     time.Duration // 距下一块生成的剩余时间
	grav      time.Duration // 下落时间累计
	lockTimer time.Duration // 锁定倒计时，只在落地状态下递减
	grounded  bool          // 是否落地（下一格被挡）
	moves     int           // 本次落地以来已用的移动/旋转次数
	lowestY   int           // 本块到达过的最低格子所在行（最大 y）

	soft  bool // 软降是否按住
	score int
	lines int
	state State

	rev uint64 // 状态版本号：任何影响画面的变化都递增，供界面层按需重绘
}

// newEngine 以给定种子开一局：填满队列并立即生成第一块。
func newEngine(seed int64) *Engine {
	e := &Engine{rand: rand.New(rand.NewSource(seed)), state: StatePlaying}
	e.refill()
	e.enter(e.spawnPiece(e.draw()))
	return e
}

// State 返回本局状态。
func (e *Engine) State() State { return e.state }

// Score 返回总分，Lines 返回累计消行数。
func (e *Engine) Score() int { return e.score }
func (e *Engine) Lines() int { return e.lines }

// Level 返回当前等级：从 1 开始，每 linesPerLevel 行升一级，封顶 maxLevel。
func (e *Engine) Level() int {
	return min(maxLevel, 1+e.lines/linesPerLevel)
}

// Revision 返回状态版本号：方块移动、旋转、锁定、Hold、生成新块等影响画面的变化都会使其递增。
func (e *Engine) Revision() uint64 { return e.rev }

// ===== 7-bag 与队列 =====

// draw 取出队列首位的方块，并在队列不足时补充新的一组。
func (e *Engine) draw() Kind {
	k := e.queue[0]
	e.queue = e.queue[1:]
	e.refill()
	return k
}

// refill 在队列不足 nextCount 块时追加一组打乱的 7-bag（规范 §3.3）。
func (e *Engine) refill() {
	if len(e.queue) >= nextCount {
		return
	}
	bag := make([]Kind, kindCount)
	for k := range bag {
		bag[k] = Kind(k)
	}
	e.rand.Shuffle(len(bag), func(i, j int) { bag[i], bag[j] = bag[j], bag[i] })
	e.queue = append(e.queue, bag...)
}

// Next 返回接下来的 nextCount 块，首元素为下一块。
func (e *Engine) Next() []Kind {
	out := make([]Kind, nextCount)
	copy(out, e.queue)
	return out
}

// ===== 生成 =====

// spawnPiece 返回方块的生成位置（规范 §3.4）：方块底行在规范第 21 行
// （矩阵 y = rows - 21 = 19），即包围盒顶行 y = 18；三格宽的方块与 I 从第 4 列起，
// O 从第 5 列起（列号从 1 计）。
func (e *Engine) spawnPiece(k Kind) piece {
	x := 3
	if k == O {
		x = 4
	}
	return piece{kind: k, rot: 0, x: x, y: skyY - 2}
}

// enter 让方块 p 进入场地：重置下落与锁定状态，执行生成后的立即下移；
// 生成位置被占用则 Block Out，方块保留在原地供绘制（规范 §10、A1.2.1）。
func (e *Engine) enter(p piece) {
	e.rev++
	e.cur = p
	e.active = true
	e.grav = 0
	e.moves = 0
	e.lowestY = lowestCell(p)
	e.lockTimer = lockDelay
	e.grounded = false
	if !e.grid.fits(p) {
		e.state = StateOver
		return
	}
	e.moveTo(p)
	if !e.grounded {
		e.moveTo(p.moved(0, 1))
	}
}

// lowestCell 返回方块最低格子所在的行号。
func lowestCell(p piece) int {
	low := 0
	for _, c := range p.cells() {
		low = max(low, c.y)
	}
	return low
}

// moveTo 把当前方块置于已验证合法的位置 p，并刷新落地状态与锁定计时：
//   - 最低格子到达新的更低一行：移动计数清零、计时器重置（规格第 25 条）；
//   - 落地状态下的成功移动/旋转：计时器重置并消耗一次额度，额度用尽则不再重置（第 24 条）；
//   - 空中：计时器暂停；刚落到非新低点处则沿用剩余时间（第 26 条）。
func (e *Engine) moveTo(p piece) {
	e.rev++
	wasGrounded := e.grounded
	e.cur = p
	if low := lowestCell(p); low > e.lowestY {
		e.lowestY = low
		e.moves = 0
		e.lockTimer = lockDelay
	}
	e.grounded = !e.grid.fits(p.moved(0, 1))
	if e.grounded && wasGrounded && e.moves < maxMoves {
		e.lockTimer = lockDelay
		e.moves++
	}
}

// ===== 时间推进 =====

// softDropFactor 是软降相对正常下落的速度倍数（规范 §5.5）。
const softDropFactor = 20

// fallInterval 返回指定等级下落一行所需时间：
// T(L) = (0.8 − (L−1) × 0.007)^(L−1) 秒（规范 §7），超过 maxLevel 按 maxLevel 计。
func fallInterval(level int) time.Duration {
	level = min(level, maxLevel)
	sec := math.Pow(0.8-float64(level-1)*0.007, float64(level-1))
	return time.Duration(sec * float64(time.Second))
}

// SetSoftDrop 设置软降是否按住；按住时下落速度提高 softDropFactor 倍。
// 切换时清零下落累计，使按下后严格按新速度逐行下移，不继承切换前的累计时间。
func (e *Engine) SetSoftDrop(on bool) {
	if on != e.soft {
		e.soft = on
		e.grav = 0
	}
}

// canAct 报告当前是否可以操作方块：进行中且存在当前方块（生成延迟期间不可操作）。
func (e *Engine) canAct() bool { return e.state == StatePlaying && e.active }

// Step 推进 dt：处于生成延迟则倒计时并到点生成；否则推进重力与锁定计时。
// 落地状态下方块在本步内才落地的，本步不扣锁定时间。
func (e *Engine) Step(dt time.Duration) {
	if e.state != StatePlaying {
		return
	}
	if !e.active {
		e.delay -= dt
		if e.delay <= 0 {
			e.delay = 0
			e.enter(e.spawnPiece(e.draw()))
		}
		return
	}
	wasGrounded := e.grounded
	e.applyGravity(dt)
	if e.grounded && wasGrounded {
		e.lockTimer -= dt
		if e.lockTimer <= 0 {
			e.lock()
		}
	}
}

// applyGravity 按累计时间下移方块：每满一个间隔下移一格，一帧可下移多格；
// 被挡住时清空累计。软降期间每下移一格加 1 分。
func (e *Engine) applyGravity(dt time.Duration) {
	interval := fallInterval(e.Level())
	if e.soft {
		interval /= softDropFactor
	}
	e.grav += dt
	for e.grav >= interval {
		q, ok := e.grid.shifted(e.cur, 0, 1)
		if !ok {
			e.grav = 0
			e.grounded = true
			return
		}
		e.moveTo(q)
		if e.soft {
			e.score++
		}
		e.grav -= interval
	}
}

// dropDistance 返回方块从当前位置到落点的行数（Ghost 与硬降共用）。
func (m *matrix) dropDistance(p piece) int {
	d := 0
	for {
		q, ok := m.shifted(p, 0, 1)
		if !ok {
			return d
		}
		p = q
		d++
	}
}

// HardDrop 硬降：立即落到落点并锁定，每下移一格加 2 分（规范 §5.4）。
func (e *Engine) HardDrop() {
	if !e.canAct() {
		return
	}
	d := e.grid.dropDistance(e.cur)
	e.cur = e.cur.moved(0, d)
	e.score += 2 * d
	e.lock()
}

// lineScores 是 Single / Double / Triple / Tetris 的基础分，乘以当前等级（规范 §8）。
var lineScores = [5]int{0, 100, 300, 500, 800}

// lock 锁定当前方块：写入棋盘，判定 Lock Out（规范 §10），消行计分（规范 §8），
// 判断通关，然后进入生成延迟。
func (e *Engine) lock() {
	e.rev++
	for _, c := range e.cur.cells() {
		e.grid[c.y][c.x] = int(e.cur.kind) + 1
	}
	e.active = false
	hidden := true
	for _, c := range e.cur.cells() {
		if c.y >= skyY {
			hidden = false
		}
	}
	if hidden {
		e.state = StateOver
		return
	}
	n := e.grid.clearLines()
	e.score += lineScores[n] * e.Level() // 按升级前的等级计分
	e.lines += n
	e.holdUsed = false
	if e.lines >= goalLines {
		e.state = StateCompleted
		return
	}
	e.delay = genDelay
}

// clearLines 消除所有满行，其上方方块整体下落，返回消除的行数。
func (m *matrix) clearLines() int {
	cleared := 0
	write := rows - 1
	for read := rows - 1; read >= 0; read-- {
		full := true
		for x := 0; x < cols; x++ {
			if m[read][x] == 0 {
				full = false
				break
			}
		}
		if full {
			cleared++
			continue
		}
		if write != read {
			m[write] = m[read]
		}
		write--
	}
	for ; write >= 0; write-- {
		m[write] = [cols]int{}
	}
	return cleared
}

// ===== 操作 =====

// Shift 左右移动一格：成功返回 true；目标格被挡或当前不可操作时返回 false。
func (e *Engine) Shift(dx int) bool {
	if !e.canAct() || dx == 0 {
		return false
	}
	q, ok := e.grid.shifted(e.cur, dx, 0)
	if !ok {
		return false
	}
	e.moveTo(q)
	return true
}

// Rotate 按 SRS 旋转方块：成功返回 true；全部偏移碰撞、O 旋转或当前不可操作时返回 false。
func (e *Engine) Rotate(cw bool) bool {
	if !e.canAct() {
		return false
	}
	q, ok := e.grid.rotated(e.cur, cw)
	if !ok {
		return false
	}
	e.moveTo(q)
	return true
}

// Hold 把当前方块存入 Hold 槽：槽为空则从队列取下一块，否则交换出槽中方块；
// 新方块以生成位置、生成朝向进入场地（不经过生成延迟）。两次锁定之间只能用一次。
// 成功返回 true（规范 §5.6）。
func (e *Engine) Hold() bool {
	if !e.canAct() || e.holdUsed {
		return false
	}
	var next piece
	if e.hasHold {
		next = e.spawnPiece(e.hold)
	} else {
		next = e.spawnPiece(e.draw())
	}
	e.hold = e.cur.kind
	e.hasHold = true
	e.holdUsed = true
	e.enter(next)
	return true
}

// ===== 供绘制读取的状态 =====

// Held 返回 Hold 槽中的方块；槽为空时 ok 为 false。
func (e *Engine) Held() (k Kind, ok bool) { return e.hold, e.hasHold }

// HasPiece 报告当前是否有可操作的方块（进行中且不在生成延迟内）。
func (e *Engine) HasPiece() bool { return e.canAct() }

// Current 返回当前方块；处于生成延迟或已结束时 ok 为 false。
func (e *Engine) Current() (p piece, ok bool) { return e.cur, e.canAct() }

// Cell 返回矩阵 (x, y) 处的内容：0 为空，否则为已锁定方块的 Kind+1。
func (e *Engine) Cell(x, y int) int { return e.grid[y][x] }

// Ghost 返回当前方块直接下落的落点。无当前方块，或落点与当前方块重合
// （已落地）时 ok 为 false，不绘制。
func (e *Engine) Ghost() (p piece, ok bool) {
	if !e.canAct() {
		return piece{}, false
	}
	d := e.grid.dropDistance(e.cur)
	if d == 0 {
		return piece{}, false
	}
	return e.cur.moved(0, d), true
}
