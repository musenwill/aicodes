package main

import (
	"fmt"
	"image"
	"math/rand"
	"strings"
	"testing"
	"time"

	"github.com/hajimehoshi/ebiten/v2"
)

// ===== 测试辅助 =====

// testLoad 用 ASCII 行自下而上填充矩阵可见区的底部若干行（第一行是最低行）：
// '.' 为空，其余字符（X 或方块字母）表示该格已被占用。每行必须正好 10 个字符。
func testLoad(lines ...string) *matrix {
	m := &matrix{}
	for i, line := range lines {
		if len(line) != cols {
			panic(fmt.Sprintf("测试棋盘行宽必须为 %d：%q", cols, line))
		}
		y := rows - 1 - i
		for x, ch := range line {
			if ch != '.' {
				m[y][x] = 1
			}
		}
	}
	return m
}

// testASCII 把矩阵可见区渲染成 ASCII（自上而下，每行 10 字符），用于整体比较。
func (m *matrix) testASCII() string {
	s := ""
	for y := skyY; y < rows; y++ {
		for x := 0; x < cols; x++ {
			if m[y][x] != 0 {
				s += "X"
			} else {
				s += "."
			}
		}
		s += "\n"
	}
	return s
}

// testFullExcept 返回一个除给定格子外全部占用的矩阵，用于逼出指定的踢墙偏移。
func testFullExcept(free ...[4]pos) *matrix {
	m := &matrix{}
	for y := range m {
		for x := range m[y] {
			m[y][x] = 1
		}
	}
	for _, group := range free {
		for _, c := range group {
			m[c.y][c.x] = 0
		}
	}
	return m
}

// testShapeASCII 把 kind 在朝向 rot 下的形状渲染成方块字母组成的 ASCII 图。
func testShapeASCII(k Kind, rot int) string {
	n := boxSize(k)
	grid := make([][]byte, n)
	for i := range grid {
		grid[i] = make([]byte, n)
		for j := range grid[i] {
			grid[i][j] = '.'
		}
	}
	for _, c := range shapes[k][rot] {
		grid[c.y][c.x] = k.String()[0]
	}
	s := ""
	for _, row := range grid {
		s += string(row) + "\n"
	}
	return s
}

// ===== 形状与朝向 =====

// TestShapes 校验 7 种方块 4 个朝向的格子集合与 SRS 标准朝向图一致。
func TestShapes(t *testing.T) {
	cases := []struct {
		kind Kind
		want [4]string
	}{
		{I, [4]string{
			"....\nIIII\n....\n....\n",
			"..I.\n..I.\n..I.\n..I.\n",
			"....\n....\nIIII\n....\n",
			".I..\n.I..\n.I..\n.I..\n",
		}},
		{O, [4]string{"OO\nOO\n", "OO\nOO\n", "OO\nOO\n", "OO\nOO\n"}},
		{T, [4]string{
			".T.\nTTT\n...\n",
			".T.\n.TT\n.T.\n",
			"...\nTTT\n.T.\n",
			".T.\nTT.\n.T.\n",
		}},
		{S, [4]string{
			".SS\nSS.\n...\n",
			".S.\n.SS\n..S\n",
			"...\n.SS\nSS.\n",
			"S..\nSS.\n.S.\n",
		}},
		{Z, [4]string{
			"ZZ.\n.ZZ\n...\n",
			"..Z\n.ZZ\n.Z.\n",
			"...\nZZ.\n.ZZ\n",
			".Z.\nZZ.\nZ..\n",
		}},
		{J, [4]string{
			"J..\nJJJ\n...\n",
			".JJ\n.J.\n.J.\n",
			"...\nJJJ\n..J\n",
			".J.\n.J.\nJJ.\n",
		}},
		{L, [4]string{
			"..L\nLLL\n...\n",
			".L.\n.L.\n.LL\n",
			"...\nLLL\nL..\n",
			"LL.\n.L.\n.L.\n",
		}},
	}
	for _, tc := range cases {
		for rot := 0; rot < 4; rot++ {
			if got := testShapeASCII(tc.kind, rot); got != tc.want[rot] {
				t.Errorf("%s 朝向 %d 形状不符:\n got:\n%s want:\n%s", tc.kind, rot, got, tc.want[rot])
			}
		}
	}
}

// ===== SRS 踢墙 =====

// TestKickTables 校验两张踢墙表的数值与规格第 14 条完全一致（x 右正、y 上正）。
func TestKickTables(t *testing.T) {
	type transition struct{ from, to int }
	type entry struct {
		from, to int
		want     [5]pos
	}
	jlstz := []entry{
		{0, 1, [5]pos{{0, 0}, {-1, 0}, {-1, 1}, {0, -2}, {-1, -2}}},
		{1, 0, [5]pos{{0, 0}, {1, 0}, {1, -1}, {0, 2}, {1, 2}}},
		{1, 2, [5]pos{{0, 0}, {1, 0}, {1, -1}, {0, 2}, {1, 2}}},
		{2, 1, [5]pos{{0, 0}, {-1, 0}, {-1, 1}, {0, -2}, {-1, -2}}},
		{2, 3, [5]pos{{0, 0}, {1, 0}, {1, 1}, {0, -2}, {1, -2}}},
		{3, 2, [5]pos{{0, 0}, {-1, 0}, {-1, -1}, {0, 2}, {-1, 2}}},
		{3, 0, [5]pos{{0, 0}, {-1, 0}, {-1, -1}, {0, 2}, {-1, 2}}},
		{0, 3, [5]pos{{0, 0}, {1, 0}, {1, 1}, {0, -2}, {1, -2}}},
	}
	iPiece := []entry{
		{0, 1, [5]pos{{0, 0}, {-2, 0}, {1, 0}, {-2, -1}, {1, 2}}},
		{1, 0, [5]pos{{0, 0}, {2, 0}, {-1, 0}, {2, 1}, {-1, -2}}},
		{1, 2, [5]pos{{0, 0}, {-1, 0}, {2, 0}, {-1, 2}, {2, -1}}},
		{2, 1, [5]pos{{0, 0}, {1, 0}, {-2, 0}, {1, -2}, {-2, 1}}},
		{2, 3, [5]pos{{0, 0}, {2, 0}, {-1, 0}, {2, 1}, {-1, -2}}},
		{3, 2, [5]pos{{0, 0}, {-2, 0}, {1, 0}, {-2, -1}, {1, 2}}},
		{3, 0, [5]pos{{0, 0}, {1, 0}, {-2, 0}, {1, -2}, {-2, 1}}},
		{0, 3, [5]pos{{0, 0}, {-1, 0}, {2, 0}, {-1, 2}, {2, -1}}},
	}
	for _, tc := range []struct {
		kind Kind
		list []entry
	}{{T, jlstz}, {I, iPiece}} {
		for _, e := range tc.list {
			if got := kickTests(tc.kind, e.from, e.to); got != e.want {
				t.Errorf("%s %d→%d 偏移表不符: got %v want %v", tc.kind, e.from, e.to, got, e.want)
			}
		}
	}
	// JLSTZ 共用一张表。
	for _, k := range []Kind{S, Z, J, L} {
		for _, e := range jlstz {
			if got := kickTests(k, e.from, e.to); got != e.want {
				t.Errorf("%s %d→%d 偏移表应与 T 相同: got %v", k, e.from, e.to, got)
			}
		}
	}
}

// TestRotatedPicksFirstFreeKick 对每个转换、每个偏移序号构造一个只有该偏移可用的
// 棋盘，验证按表顺序取第一个不碰撞的偏移。若某偏移的格子集合包含了更早偏移的
// 全部格子，则"只放开它"必然也放开更早的偏移——这是 SRS 表本身的性质（该偏移对
// 这个方块永远轮不到），这样的组合跳过不计。
func TestRotatedPicksFirstFreeKick(t *testing.T) {
	covered, skipped := 0, 0
	for _, k := range []Kind{I, T, S, Z, J, L} {
		for from := 0; from < 4; from++ {
			for _, cw := range []bool{true, false} {
				p := piece{kind: k, rot: from, x: 3, y: 22}
				cands := kickCandidates(p, cw)
				for i := 1; i < len(cands); i++ {
					m := testFullExcept(p.cells(), cands[i].cells())
					blocked := false
					for j := 0; j < i; j++ {
						if m.fits(cands[j]) {
							blocked = true
						}
					}
					if blocked {
						skipped++
						continue
					}
					covered++
					got, ok := m.rotated(p, cw)
					if !ok || got != cands[i] {
						t.Errorf("%s %d cw=%v 应命中偏移 %d: got ok=%v %+v want %+v", k, from, cw, i, ok, got, cands[i])
					}
				}
			}
		}
	}
	t.Logf("可达偏移组合 %d 个，结构性不可达 %d 个", covered, skipped)
	if covered < 100 {
		t.Errorf("覆盖的偏移组合过少: %d", covered)
	}
}

// TestRotatedRealistic 用真实场景验证踢墙的坐标方向：贴地抬高、贴墙、悬空下落。
func TestRotatedRealistic(t *testing.T) {
	cases := []struct {
		name string
		m    *matrix
		p    piece
		cw   bool
		want piece
	}{
		{
			name: "T 贴地顺时针旋转：抬高一行、左移一格",
			m:    testLoad(),
			p:    piece{kind: T, rot: 0, x: 3, y: 38},
			cw:   true,
			want: piece{kind: T, rot: 1, x: 2, y: 37},
		},
		{
			name: "T 左墙贴地逆时针旋转：抬高一行、右移一格",
			m:    testLoad(),
			p:    piece{kind: T, rot: 0, x: 0, y: 38},
			cw:   false,
			want: piece{kind: T, rot: 3, x: 1, y: 37},
		},
		{
			name: "I 贴地顺时针旋转：抬高两行、右移一格",
			m:    testLoad(),
			p:    piece{kind: I, rot: 0, x: 3, y: 38},
			cw:   true,
			want: piece{kind: I, rot: 1, x: 4, y: 36},
		},
		{
			name: "I 竖在右墙转平：左移一格",
			m:    testLoad(),
			p:    piece{kind: I, rot: 1, x: 7, y: 30},
			cw:   true,
			want: piece{kind: I, rot: 2, x: 6, y: 30},
		},
		{
			name: "Z 左墙、右侧与左下被挡：向下两格落入空处",
			m:    testLoad("..........", "..........", "X.........", "X.........", "..X......."),
			p:    piece{kind: Z, rot: 0, x: 0, y: 35},
			cw:   true,
			want: piece{kind: Z, rot: 1, x: 0, y: 37},
		},
		{
			name: "无阻挡时原位旋转",
			m:    testLoad(),
			p:    piece{kind: L, rot: 2, x: 4, y: 25},
			cw:   false,
			want: piece{kind: L, rot: 1, x: 4, y: 25},
		},
	}
	for _, tc := range cases {
		got, ok := tc.m.rotated(tc.p, tc.cw)
		if !ok || got != tc.want {
			t.Errorf("%s: got ok=%v %+v want %+v", tc.name, ok, got, tc.want)
		}
	}
}

// TestRotatedFailureKeepsState 验证所有偏移都碰撞时旋转失败且方块不变。
func TestRotatedFailureKeepsState(t *testing.T) {
	p := piece{kind: T, rot: 0, x: 3, y: 22}
	m := testFullExcept(p.cells())
	for _, cw := range []bool{true, false} {
		got, ok := m.rotated(p, cw)
		if ok || got != p {
			t.Errorf("cw=%v: 应旋转失败且不变, got ok=%v %+v", cw, ok, got)
		}
	}
}

// TestRotatedOIsNoop 验证 O 旋转不改变形状与位置。
func TestRotatedOIsNoop(t *testing.T) {
	p := piece{kind: O, rot: 0, x: 4, y: 20}
	m := testLoad()
	for _, cw := range []bool{true, false} {
		got, ok := m.rotated(p, cw)
		if ok || got != p {
			t.Errorf("cw=%v: O 旋转应为无变化, got ok=%v %+v", cw, ok, got)
		}
	}
}

// ===== 移动与碰撞 =====

// TestShifted 验证左右移动的边界与阻挡，以及向下移动的地板与阻挡。
func TestShifted(t *testing.T) {
	cases := []struct {
		name   string
		m      *matrix
		p      piece
		dx, dy int
		want   piece
		wantOK bool
	}{
		{name: "左移成功", m: testLoad(), p: piece{kind: T, rot: 0, x: 3, y: 20}, dx: -1, want: piece{kind: T, rot: 0, x: 2, y: 20}, wantOK: true},
		{name: "右移成功", m: testLoad(), p: piece{kind: T, rot: 0, x: 3, y: 20}, dx: 1, want: piece{kind: T, rot: 0, x: 4, y: 20}, wantOK: true},
		{name: "左墙外不可移", m: testLoad(), p: piece{kind: T, rot: 0, x: 0, y: 20}, dx: -1, want: piece{kind: T, rot: 0, x: 0, y: 20}},
		{name: "右墙外不可移", m: testLoad(), p: piece{kind: I, rot: 0, x: 6, y: 18}, dx: 1, want: piece{kind: I, rot: 0, x: 6, y: 18}},
		{name: "被方块挡住不可移", m: testLoad("..........", "..........", "....X....."), p: piece{kind: O, rot: 0, x: 2, y: 36}, dx: 1, want: piece{kind: O, rot: 0, x: 2, y: 36}},
		{name: "下移成功", m: testLoad(), p: piece{kind: T, rot: 0, x: 3, y: 20}, dy: 1, want: piece{kind: T, rot: 0, x: 3, y: 21}, wantOK: true},
		{name: "地板下不可移", m: testLoad(), p: piece{kind: O, rot: 0, x: 4, y: 38}, dy: 1, want: piece{kind: O, rot: 0, x: 4, y: 38}},
		{name: "被方块挡住不可下移", m: testLoad("..........", "....X....."), p: piece{kind: T, rot: 0, x: 3, y: 36}, dy: 1, want: piece{kind: T, rot: 0, x: 3, y: 36}},
		{name: "顶部之外不可移", m: testLoad(), p: piece{kind: I, rot: 1, x: 3, y: 0}, dy: -1, want: piece{kind: I, rot: 1, x: 3, y: 0}},
	}
	for _, tc := range cases {
		got, ok := tc.m.shifted(tc.p, tc.dx, tc.dy)
		if ok != tc.wantOK || got != tc.want {
			t.Errorf("%s: got ok=%v %+v want ok=%v %+v", tc.name, ok, got, tc.wantOK, tc.want)
		}
	}
}

// TestFits 验证碰撞判定：出界、与已占用格重叠均为不合法。
func TestFits(t *testing.T) {
	cases := []struct {
		name string
		m    *matrix
		p    piece
		want bool
	}{
		{name: "空棋盘合法", m: testLoad(), p: piece{kind: T, rot: 0, x: 3, y: 20}, want: true},
		{name: "隐藏区合法", m: testLoad(), p: piece{kind: T, rot: 0, x: 3, y: 18}, want: true},
		{name: "右侧出界", m: testLoad(), p: piece{kind: I, rot: 0, x: 7, y: 18}, want: false},
		{name: "下方出界", m: testLoad(), p: piece{kind: I, rot: 1, x: 3, y: 38}, want: false},
		{name: "与方块重叠", m: testLoad("..........", "....X....."), p: piece{kind: T, rot: 0, x: 3, y: 37}, want: false},
	}
	for _, tc := range cases {
		if got := tc.m.fits(tc.p); got != tc.want {
			t.Errorf("%s: got %v want %v", tc.name, got, tc.want)
		}
	}
}

// ===== 引擎：7-bag、队列与生成 =====

// testEngine 返回一个指定种子的引擎：空棋盘、队列已填满、尚无当前方块，
// 供用例自行布置后调用 enter。
func testEngine(seed int64) *Engine {
	e := &Engine{rand: rand.New(rand.NewSource(seed)), state: StatePlaying}
	e.refill()
	return e
}

// TestBagIsPermutation 验证 7-bag：固定种子可复现，任意连续 7 块恰为七种方块。
func TestBagIsPermutation(t *testing.T) {
	const n = 70
	a, b := testEngine(42), testEngine(42)
	seen := make(map[Kind]int)
	for i := 0; i < n; i++ {
		k := a.draw()
		if k != b.draw() {
			t.Fatalf("第 %d 块：相同种子的序列应一致", i)
		}
		seen[k]++
		if (i+1)%7 == 0 {
			for kind := Kind(0); kind < kindCount; kind++ {
				if seen[kind] != 1 {
					t.Errorf("第 %d 组 7-bag 中 %s 出现 %d 次", i/7, kind, seen[kind])
				}
			}
			seen = make(map[Kind]int)
		}
	}
}

// TestQueueRefill 验证队列在不足 3 块时补充新的一组，Next 始终能显示 3 块。
func TestQueueRefill(t *testing.T) {
	e := testEngine(1)
	if len(e.queue) != 7 {
		t.Fatalf("初始队列长度应为 7，got %d", len(e.queue))
	}
	for i := 0; i < 4; i++ {
		e.draw()
	}
	if len(e.queue) != 3 {
		t.Fatalf("取走 4 块后队列应剩 3，got %d", len(e.queue))
	}
	e.draw()
	if len(e.queue) != 9 {
		t.Fatalf("取走第 5 块后应补充一组到 9，got %d", len(e.queue))
	}
	if got := len(e.Next()); got != 3 {
		t.Fatalf("Next 应显示 3 块，got %d", got)
	}
}

// TestSpawnPosition 验证生成位置：底行在规范的第 21 行（矩阵 y=19），列与规格一致；
// 空棋盘上生成后立即下移一格，底行落到可见区首行。
func TestSpawnPosition(t *testing.T) {
	// 规范第 21 行对应 y = rows - 21 = 19；立即下移后底行在 y = 20。
	cases := []struct {
		kind    Kind
		wantGen [4]pos // 生成瞬间的绝对坐标
	}{
		{T, [4]pos{{4, 18}, {3, 19}, {4, 19}, {5, 19}}},
		{J, [4]pos{{3, 18}, {3, 19}, {4, 19}, {5, 19}}},
		{L, [4]pos{{5, 18}, {3, 19}, {4, 19}, {5, 19}}},
		{S, [4]pos{{4, 18}, {5, 18}, {3, 19}, {4, 19}}},
		{Z, [4]pos{{3, 18}, {4, 18}, {4, 19}, {5, 19}}},
		{I, [4]pos{{3, 19}, {4, 19}, {5, 19}, {6, 19}}},
		{O, [4]pos{{4, 18}, {5, 18}, {4, 19}, {5, 19}}},
	}
	for _, tc := range cases {
		e := testEngine(1)
		p := e.spawnPiece(tc.kind)
		if got := p.cells(); got != tc.wantGen {
			t.Errorf("%s 生成位置不符: got %v want %v", tc.kind, got, tc.wantGen)
		}
		e.enter(p)
		if !e.active || e.state != StatePlaying {
			t.Fatalf("%s: 空棋盘上生成后应处于进行中且有当前方块", tc.kind)
		}
		want := p.moved(0, 1)
		if e.cur != want {
			t.Errorf("%s 生成后应立即下移一格: got %+v want %+v", tc.kind, e.cur, want)
		}
		// 底行应落在可见区首行（y = skyY）；带凸起的方块其凸起仍在隐藏区。
		lowest := 0
		for _, c := range e.cur.cells() {
			lowest = max(lowest, c.y)
		}
		if lowest != skyY {
			t.Errorf("%s 下移后底行应在 y=%d，got %d", tc.kind, skyY, lowest)
		}
		if e.grounded || e.lockTimer != lockDelay {
			t.Errorf("%s 生成后应处于空中、计时器为满: grounded=%v timer=%v", tc.kind, e.grounded, e.lockTimer)
		}
	}
}

// TestSpawnBlockedStays 验证生成后下方被挡时不移动，停在生成位置并处于落地状态。
func TestSpawnBlockedStays(t *testing.T) {
	e := testEngine(1)
	e.grid[20][3] = 1 // 挡住生成后下移的目标格
	e.enter(e.spawnPiece(T))
	if want := (piece{kind: T, rot: 0, x: 3, y: 18}); e.cur != want {
		t.Errorf("被挡时应停在生成位置: got %+v want %+v", e.cur, want)
	}
	if !e.grounded {
		t.Error("被挡时应处于落地状态")
	}
}

// TestBlockOut 验证生成位置被占用时游戏结束，当前方块仍保留供绘制。
func TestBlockOut(t *testing.T) {
	e := testEngine(1)
	e.grid[19][4] = 1 // 占用 T 的生成格子（隐藏区）
	e.enter(e.spawnPiece(T))
	if e.state != StateOver || !e.active || e.cur.kind != T {
		t.Errorf("Block Out: state=%v active=%v cur=%v", e.state, e.active, e.cur)
	}
}

// TestNewEngineSpawnsImmediately 验证开局立即生成第一块，无需生成延迟。
func TestNewEngineSpawnsImmediately(t *testing.T) {
	e := newEngine(7)
	if e.state != StatePlaying || !e.active || e.delay != 0 {
		t.Fatalf("开局应立即生成: state=%v active=%v delay=%v", e.state, e.active, e.delay)
	}
	if next := e.Next(); len(next) != 3 {
		t.Errorf("Next 应为 3 块，got %d", len(next))
	}
}

// ===== 引擎：重力、软降、硬降 =====

// TestFallInterval 校验 15 个等级的每行下落时间与规范 §7 的表格一致（误差 < 1ms），
// 超过 15 级后速度不再变化。
func TestFallInterval(t *testing.T) {
	want := []time.Duration{
		1000, 793, 618, 473, 355, 262, 190, 135, 94, 64, 43, 28, 18, 11, 7,
	}
	for level, w := range want {
		if got := fallInterval(level + 1); absDuration(got-w*time.Millisecond) >= time.Millisecond {
			t.Errorf("等级 %d: got %v want %v", level+1, got, w*time.Millisecond)
		}
	}
	if fallInterval(15) != fallInterval(20) {
		t.Error("超过 15 级后下落时间应与 15 级相同")
	}
}

// TestGravityLevel1 验证 1 级每秒下落一行，按时间累计而非帧数。
func TestGravityLevel1(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	e.Step(999 * time.Millisecond)
	if e.cur.y != 19 {
		t.Fatalf("累计不足 1s 不应下移: y=%d", e.cur.y)
	}
	e.Step(time.Millisecond)
	if e.cur.y != 20 {
		t.Fatalf("累计满 1s 应下移一行: y=%d", e.cur.y)
	}
	e.Step(time.Second)
	if e.cur.y != 21 {
		t.Fatalf("再过 1s 应再下移一行: y=%d", e.cur.y)
	}
}

// TestGravityMultipleRowsPerStep 验证高等级一帧可下移多格，落到地面即停且不穿透。
func TestGravityMultipleRowsPerStep(t *testing.T) {
	e := testEngine(1)
	e.lines = 140 // 15 级：每行 7ms
	e.enter(e.spawnPiece(T))
	e.Step(16 * time.Millisecond) // 16ms ÷ 7ms = 2 行
	if e.cur.y != 21 {
		t.Fatalf("15 级一帧 16ms 应下移 2 行: y=%d", e.cur.y)
	}
	e.Step(time.Second)
	if want := (piece{kind: T, rot: 0, x: 3, y: 38}); e.cur != want {
		t.Fatalf("长帧后应停在地面: got %+v want %+v", e.cur, want)
	}
	if !e.grounded || !e.active || e.state != StatePlaying {
		t.Fatalf("落地后应处于落地状态、尚未锁定: grounded=%v active=%v state=%v", e.grounded, e.active, e.state)
	}
}

// TestSoftDrop 验证软降速度为 20 倍（1 级每 50ms 一行）、每下移一格加 1 分，
// 松开后恢复正常速度。
func TestSoftDrop(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	e.SetSoftDrop(true)
	e.Step(49 * time.Millisecond)
	if e.cur.y != 19 || e.score != 0 {
		t.Fatalf("软降累计不足 50ms 不应下移: y=%d score=%d", e.cur.y, e.score)
	}
	e.Step(time.Millisecond)
	if e.cur.y != 20 || e.score != 1 {
		t.Fatalf("软降满 50ms 应下移一行并加 1 分: y=%d score=%d", e.cur.y, e.score)
	}
	e.Step(time.Second)
	if e.cur.y != 38 || e.score != 19 {
		t.Fatalf("软降到底应共下移 19 行: y=%d score=%d", e.cur.y, e.score)
	}
	if !e.active || e.state != StatePlaying {
		t.Fatal("软降落到地面不应锁定")
	}
	e.HardDrop()
	e.Step(genDelay)
	e.SetSoftDrop(false)
	e.Step(50 * time.Millisecond)
	if e.cur.y != 19 {
		t.Fatalf("松开软降后 50ms 不应下移: y=%d", e.cur.y)
	}
}

// TestHardDrop 验证硬降立即落底并锁定、每行加 2 分，经过生成延迟后出现下一块。
func TestHardDrop(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	next := e.Next()[0]
	e.HardDrop()
	if e.active || e.delay != genDelay {
		t.Fatalf("硬降后应锁定并进入生成延迟: active=%v delay=%v", e.active, e.delay)
	}
	if e.score != 38 { // 从 y=19 落到 y=38，共 19 行
		t.Errorf("硬降 19 行应加 38 分: got %d", e.score)
	}
	for _, c := range [4]pos{{4, 38}, {3, 39}, {4, 39}, {5, 39}} {
		if e.grid[c.y][c.x] != int(T)+1 {
			t.Errorf("硬降后方块应写入棋盘 %v", c)
		}
	}
	e.Step(genDelay - 1)
	if e.active {
		t.Fatal("生成延迟未满不应生成新块")
	}
	e.Step(time.Millisecond)
	if !e.active || e.cur.kind != next || e.cur.y != 19 {
		t.Fatalf("生成延迟结束后应生成下一块 %v: active=%v cur=%+v", next, e.active, e.cur)
	}
}

// TestHardDropWhenGrounded 验证已落地时硬降不加分，但仍立即锁定。
func TestHardDropWhenGrounded(t *testing.T) {
	e := testEngine(1)
	e.grid[20][3] = 1
	e.enter(e.spawnPiece(T)) // 生成后被挡，停在 y=18
	e.HardDrop()
	if e.score != 0 || e.active {
		t.Errorf("已落地时硬降: score=%d active=%v", e.score, e.active)
	}
}

// TestGravityResetsForNewPiece 验证新方块生成时下落累计清零，不会带着上一块的累计值下移。
func TestGravityResetsForNewPiece(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	e.Step(900 * time.Millisecond)
	e.HardDrop()
	e.Step(genDelay)
	e.Step(150 * time.Millisecond)
	if e.cur.y != 19 {
		t.Fatalf("新块不应继承上一块的下落累计: y=%d", e.cur.y)
	}
}

// TestLockOut 验证整块锁定在隐藏区时游戏结束；有一部分在可见区则继续。
func TestLockOut(t *testing.T) {
	e := testEngine(1)
	for x := 3; x <= 5; x++ {
		e.grid[20][x] = 1 // 堆到可见区顶部，生成后被挡
	}
	e.enter(e.spawnPiece(T))
	e.HardDrop()
	if e.state != StateOver {
		t.Errorf("整块锁定在隐藏区应 Lock Out: state=%v", e.state)
	}

	e = testEngine(1)
	for x := 3; x <= 5; x++ {
		e.grid[21][x] = 1 // 低一行，锁定后底行在可见区
	}
	e.enter(e.spawnPiece(T))
	e.HardDrop()
	if e.state != StatePlaying || e.active || e.delay != genDelay {
		t.Errorf("有格子在可见区不应 Lock Out: state=%v active=%v delay=%v", e.state, e.active, e.delay)
	}
}

// absDuration 返回时间差的绝对值。
func absDuration(d time.Duration) time.Duration {
	if d < 0 {
		return -d
	}
	return d
}

// ===== 引擎：Extended Placement 锁定 =====

// testGroundedT 返回一个引擎：T 方块平放在空棋盘底部（y=38，已落地），供锁定用例使用。
func testGroundedT() *Engine {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	e.cur = piece{kind: T, rot: 0, x: 3, y: 38}
	e.lowestY = lowestCell(e.cur)
	e.grounded = true
	return e
}

// TestLockAfterDelay 验证落地 0.5 秒后锁定。
func TestLockAfterDelay(t *testing.T) {
	e := testGroundedT()
	e.Step(499 * time.Millisecond)
	if !e.active {
		t.Fatal("落地不足 0.5s 不应锁定")
	}
	e.Step(time.Millisecond)
	if e.active || e.delay != genDelay {
		t.Fatalf("落地满 0.5s 应锁定: active=%v delay=%v", e.active, e.delay)
	}
}

// TestLockResetByMove 验证落地状态下的成功移动重置锁定计时。
func TestLockResetByMove(t *testing.T) {
	for _, act := range []struct {
		name string
		do   func(e *Engine) bool
	}{
		{"左移", func(e *Engine) bool { return e.Shift(-1) }},
		{"右移", func(e *Engine) bool { return e.Shift(1) }},
		{"旋转", func(e *Engine) bool { return e.Rotate(true) }},
	} {
		e := testGroundedT()
		e.Step(400 * time.Millisecond)
		if !act.do(e) {
			t.Fatalf("%s: 应成功", act.name)
		}
		e.Step(400 * time.Millisecond)
		if !e.active {
			t.Errorf("%s: 成功操作应重置计时器，800ms 时不应锁定", act.name)
		}
		e.Step(100 * time.Millisecond)
		if e.active {
			t.Errorf("%s: 重置后 500ms 应锁定", act.name)
		}
	}
}

// TestLockNoResetAfter15Moves 验证 15 次移动/旋转后计时器不再重置。
func TestLockNoResetAfter15Moves(t *testing.T) {
	e := testGroundedT()
	for i := 0; i < 15; i++ {
		if !e.Shift([]int{-1, 1}[i%2]) {
			t.Fatalf("第 %d 次移动应成功", i+1)
		}
		e.Step(499 * time.Millisecond)
		if !e.active {
			t.Fatalf("第 %d 次移动后计时器应重置", i+1)
		}
	}
	if e.moves != maxMoves {
		t.Fatalf("已用次数应为 %d: got %d", maxMoves, e.moves)
	}
	if !e.Shift(1) {
		t.Fatal("第 16 次移动本身仍应成功")
	}
	e.Step(time.Millisecond)
	if e.active {
		t.Error("第 16 次移动不应再重置计时器，应随即锁定")
	}
}

// TestLockMovesResetOnNewLowest 验证方块落到比此前更低一行时，已用次数清零、计时器重置。
func TestLockMovesResetOnNewLowest(t *testing.T) {
	e := testEngine(1)
	for x := 0; x <= 2; x++ {
		e.grid[38][x] = 1 // 左侧两级台阶：顶面在 y=38，右侧是 y=39 的地面
	}
	e.enter(e.spawnPiece(T))
	e.cur = piece{kind: T, rot: 0, x: 0, y: 36}
	e.lowestY = lowestCell(e.cur)
	e.grounded = true
	for i := 0; i < 4; i++ { // 在台阶上左右挪 4 次
		if !e.Shift([]int{1, -1}[i%2]) {
			t.Fatalf("台阶上第 %d 次移动应成功", i+1)
		}
	}
	if !e.Shift(1) || !e.Shift(1) || !e.Shift(1) {
		t.Fatal("向右移出台阶应成功")
	}
	if e.grounded || e.moves != 6 {
		t.Fatalf("移出台阶后应在空中且已用 6 次: grounded=%v moves=%d", e.grounded, e.moves)
	}
	e.Step(time.Second) // 1 级每步下落一行：先到 y=37（仍空中，已是新低点）
	e.Step(time.Second) // 再落到更低的地面
	if want := (piece{kind: T, rot: 0, x: 3, y: 38}); e.cur != want || !e.grounded {
		t.Fatalf("应落到地面: cur=%+v grounded=%v", e.cur, e.grounded)
	}
	if e.moves != 0 || e.lockTimer != lockDelay {
		t.Errorf("落到新低点应清零次数并重置计时器: moves=%d timer=%v", e.moves, e.lockTimer)
	}
	e.Step(499 * time.Millisecond)
	if !e.active {
		t.Error("重置后 499ms 不应锁定")
	}
}

// TestLockTimerPausesWhenLifted 验证操作使方块离地后计时器暂停（不重置），
// 落回同一最低行时继续倒计时而非重置。
func TestLockTimerPausesWhenLifted(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	e.cur = piece{kind: T, rot: 1, x: 3, y: 37} // 竖向 T，脚踩地板（第 39 行）
	e.lowestY = lowestCell(e.cur)
	e.grounded = true
	e.Step(300 * time.Millisecond) // 剩 200ms
	if !e.Rotate(false) {
		t.Fatal("竖转横应成功")
	}
	if e.grounded || e.lockTimer != 200*time.Millisecond {
		t.Fatalf("转成横向后底行抬到第 38 行，应离地且计时器保持 200ms: grounded=%v timer=%v", e.grounded, e.lockTimer)
	}
	e.Step(300 * time.Millisecond) // 空中：计时器暂停
	if e.lockTimer != 200*time.Millisecond || !e.active {
		t.Fatalf("空中计时器应暂停在 200ms: timer=%v active=%v", e.lockTimer, e.active)
	}
	e.Step(700 * time.Millisecond) // 落回地板：最低行仍是 39，不是新低点
	if !e.grounded || e.lockTimer != 200*time.Millisecond {
		t.Fatalf("落回同一最低行应沿用剩余时间: grounded=%v timer=%v", e.grounded, e.lockTimer)
	}
	e.Step(199 * time.Millisecond)
	if !e.active {
		t.Fatal("剩余 199ms 时不应锁定")
	}
	e.Step(time.Millisecond)
	if e.active {
		t.Error("剩余时间用完应锁定")
	}
}

// TestLockTimerResetsWhenLandingLower 验证离地后落到比此前更低一行时计时器重置为 0.5s。
func TestLockTimerResetsWhenLandingLower(t *testing.T) {
	e := testEngine(1)
	e.grid[39][4] = 1 // 单格垫脚
	e.enter(e.spawnPiece(T))
	e.cur = piece{kind: T, rot: 1, x: 3, y: 36} // 竖向 T 踩在垫脚上（脚在第 38 行）
	e.lowestY = lowestCell(e.cur)
	e.grounded = true
	e.Step(300 * time.Millisecond) // 剩 200ms
	if !e.Rotate(false) {
		t.Fatal("竖转横应成功")
	}
	e.Step(time.Second) // 横向 T 下落一行、跨在垫脚上落回：最低行仍是 38，沿用 200ms
	if !e.grounded || e.lockTimer != 200*time.Millisecond {
		t.Fatalf("落回同一最低行应沿用剩余时间: grounded=%v timer=%v", e.grounded, e.lockTimer)
	}
	if !e.Shift(1) || !e.Shift(1) {
		t.Fatal("右移两格离开垫脚应成功")
	}
	if e.grounded {
		t.Fatal("离开垫脚后应在空中")
	}
	e.Step(time.Second) // 落到地板：最低行 39，比此前更低
	if want := (piece{kind: T, rot: 0, x: 5, y: 38}); e.cur != want || !e.grounded {
		t.Fatalf("应落到地板: cur=%+v grounded=%v", e.cur, e.grounded)
	}
	if e.lockTimer != lockDelay || e.moves != 0 {
		t.Errorf("落到更低一行应重置计时器并清零次数: timer=%v moves=%d", e.lockTimer, e.moves)
	}
	e.Step(400 * time.Millisecond)
	if !e.active {
		t.Error("重置后 400ms 不应锁定")
	}
}

// TestFailedInputDoesNotResetLock 验证失败或不改变位置的输入不重置计时器。
func TestFailedInputDoesNotResetLock(t *testing.T) {
	e := testGroundedT()
	e.cur = e.cur.moved(-3, 0) // 移到左墙
	e.grid[37][2] = 1          // 封住唯一的踢墙出口，逆时针旋转必然失败
	e.lowestY = lowestCell(e.cur)
	e.Step(300 * time.Millisecond)
	if e.Shift(-1) {
		t.Fatal("撞左墙的移动应失败")
	}
	if e.Rotate(false) || e.lockTimer != 200*time.Millisecond {
		t.Fatalf("失败输入不应重置计时器: timer=%v", e.lockTimer)
	}
	e.Step(200 * time.Millisecond)
	if e.active {
		t.Error("失败的输入不应延长锁定时间")
	}

	o := testEngine(1)
	o.enter(o.spawnPiece(O))
	o.cur = piece{kind: O, rot: 0, x: 4, y: 38}
	o.lowestY = lowestCell(o.cur)
	o.grounded = true
	o.Step(300 * time.Millisecond)
	if o.Rotate(true) || o.lockTimer != 200*time.Millisecond {
		t.Errorf("O 旋转无变化，不应重置计时器: timer=%v", o.lockTimer)
	}
}

// TestInputsIgnoredDuringDelay 验证生成延迟期间的操作全部无效。
func TestInputsIgnoredDuringDelay(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	e.HardDrop()
	before := e.cur
	if e.Shift(1) || e.Rotate(true) || e.Hold() {
		t.Fatal("生成延迟期间的操作应返回 false")
	}
	e.HardDrop() // 无返回值，靠下面的状态断言验证其无效
	if e.cur != before || e.active || e.state != StatePlaying {
		t.Fatalf("生成延迟期间状态不应改变: cur=%+v active=%v state=%v", e.cur, e.active, e.state)
	}
}

// TestShiftAndRotate 验证引擎级移动与旋转：成功返回 true 并更新位置，被挡返回 false。
func TestShiftAndRotate(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T)) // y=19，x=3
	if !e.Shift(1) || e.cur.x != 4 {
		t.Fatal("右移应成功")
	}
	if !e.Shift(-1) || e.cur.x != 3 {
		t.Fatal("左移应成功")
	}
	if !e.Rotate(true) || e.cur.rot != 1 {
		t.Fatal("顺时针旋转应成功")
	}
	if !e.Rotate(false) || e.cur.rot != 0 {
		t.Fatal("逆时针旋转应回到原朝向")
	}
	if e.Shift(0) {
		t.Error("位移 0 应返回 false")
	}
	for i := 0; i < 3; i++ {
		e.Shift(-1)
	}
	if e.Shift(-1) {
		t.Error("撞左墙应返回 false")
	}
}

// ===== 引擎：消行、计分、等级 =====

// testDropColumnI 返回一个引擎：棋盘按 lines 布置，一根竖向 I 停在第 9 列的
// 第 36~39 行（已落地），调用 HardDrop 即可锁定它。
func testDropColumnI(lines ...string) *Engine {
	e := testEngine(1)
	e.grid = *testLoad(lines...)
	e.cur = piece{kind: I, rot: 1, x: 7, y: 36}
	e.lowestY = lowestCell(e.cur)
	e.grounded = true
	e.active = true
	return e
}

// repeatLine 返回 n 个相同的棋盘行。
func repeatLine(line string, n int) []string {
	out := make([]string, n)
	for i := range out {
		out[i] = line
	}
	return out
}

// TestClearLines 验证锁定后消除满行：0~4 行、不相邻多行、上方方块下落。
func TestClearLines(t *testing.T) {
	full := "XXXXXXXXX." // 只差第 9 列
	cases := []struct {
		name  string
		lines []string
		want  []string // 期望的底部若干行（自下而上），其余为空
	}{
		{"无满行", []string{"XXXXXXX...", ".........."}, []string{"XXXXXXX..X", ".........X", ".........X", ".........X"}},
		{"单消", repeatLine(full, 1), []string{".........X", ".........X", ".........X"}},
		{"双消", repeatLine(full, 2), []string{".........X", ".........X"}},
		{"三消", repeatLine(full, 3), []string{".........X"}},
		{"四消", repeatLine(full, 4), nil},
		{"不相邻两行", []string{full, "..........", full, ".........."}, []string{".........X", ".........X"}},
		{"上方方块随之下落", []string{full, "..........", "..........", "X....X...."}, []string{".........X", ".........X", "X....X...X"}},
	}
	for _, tc := range cases {
		e := testDropColumnI(tc.lines...)
		e.HardDrop()
		got := e.grid.testASCII()
		want := strings.Repeat("..........\n", 20-len(tc.want))
		for i := len(tc.want) - 1; i >= 0; i-- {
			want += tc.want[i] + "\n"
		}
		if got != want {
			t.Errorf("%s: 消行后棋盘不符\n got:\n%s want:\n%s", tc.name, got, want)
		}
	}
}

// TestLineScores 验证消行得分：Single 100、Double 300、Triple 500、Tetris 800，
// 均乘以当前等级（规范 §8）。
func TestLineScores(t *testing.T) {
	full := "XXXXXXXXX."
	cases := []struct {
		name  string
		lines []string
		prior int // 已有消行数，决定等级
		want  int
	}{
		{"单消 1 级", repeatLine(full, 1), 0, 100},
		{"双消 1 级", repeatLine(full, 2), 0, 300},
		{"三消 1 级", repeatLine(full, 3), 0, 500},
		{"四消 1 级", repeatLine(full, 4), 0, 800},
		{"单消 5 级", repeatLine(full, 1), 40, 500},
		{"四消 5 级", repeatLine(full, 4), 40, 4000},
		{"双消 15 级", repeatLine(full, 2), 140, 4500},
	}
	for _, tc := range cases {
		e := testDropColumnI(tc.lines...)
		e.lines = tc.prior
		e.HardDrop()
		if e.score != tc.want {
			t.Errorf("%s: 得分 got %d want %d", tc.name, e.score, tc.want)
		}
	}
}

// TestScoreUsesLevelBeforeLevelUp 验证升级那一次消行按升级前的等级计分。
func TestScoreUsesLevelBeforeLevelUp(t *testing.T) {
	e := testDropColumnI("XXXXXXXXX.")
	e.lines = 9
	e.HardDrop()
	if e.score != 100 {
		t.Errorf("第 10 行应按 1 级计 100 分: got %d", e.score)
	}
	if e.lines != 10 || e.Level() != 2 {
		t.Errorf("消第 10 行后应为 2 级: lines=%d level=%d", e.lines, e.Level())
	}
}

// TestLevelProgression 验证等级随消行数的变化与封顶。
func TestLevelProgression(t *testing.T) {
	e := testEngine(1)
	for _, tc := range []struct{ lines, want int }{{0, 1}, {9, 1}, {10, 2}, {19, 2}, {20, 3}, {140, 15}, {149, 15}, {150, 15}} {
		e.lines = tc.lines
		if got := e.Level(); got != tc.want {
			t.Errorf("消 %d 行: 等级 got %d want %d", tc.lines, got, tc.want)
		}
	}
}

// TestCompletedAt150Lines 验证累计消满 150 行即通关，之后不再响应。
func TestCompletedAt150Lines(t *testing.T) {
	e := testDropColumnI(repeatLine("XXXXXXXXX.", 4)...)
	e.lines = 146
	e.HardDrop()
	if e.state != StateCompleted || e.active || e.lines != 150 {
		t.Fatalf("消满 150 行应通关: state=%v active=%v lines=%d", e.state, e.active, e.lines)
	}
	e.Step(10 * time.Second)
	if e.active || e.state != StateCompleted {
		t.Error("通关后推进时间不应再生成方块")
	}
}

// ===== 引擎：Hold 与 Ghost =====

// TestHoldEmptyTakesNext 验证 Hold 槽为空时：当前方块入槽，下一块从队列取出并以
// 生成位置进入场地。
func TestHoldEmptyTakesNext(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	cur := e.cur.kind
	next, rest := e.Next()[0], e.Next()[1]
	if !e.Hold() {
		t.Fatal("Hold 应成功")
	}
	if k, ok := e.Held(); !ok || k != cur {
		t.Errorf("Hold 槽应存入原方块 %v: got %v %v", cur, k, ok)
	}
	if !e.active || e.cur.kind != next || e.cur.rot != 0 || e.cur.y != 19 || e.cur.x != 3 {
		t.Errorf("新方块应为队列下一块 %v 并位于生成位置: %+v", next, e.cur)
	}
	if n := e.Next(); n[0] != rest {
		t.Errorf("队列应前进一位: next=%v", n)
	}
	if !e.holdUsed || e.moves != 0 || e.lockTimer != lockDelay || e.grav != 0 {
		t.Errorf("Hold 后应标记已用且新方块状态全新: used=%v moves=%d timer=%v grav=%v", e.holdUsed, e.moves, e.lockTimer, e.grav)
	}
}

// TestHoldSwap 验证 Hold 槽非空时交换：槽中方块以生成位置、生成朝向进入场地。
func TestHoldSwap(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	e.Hold() // T 入槽，取出下一块
	e.HardDrop()
	e.Step(genDelay) // 锁定后生成新块，Hold 恢复可用
	cur := e.cur.kind
	if !e.Hold() {
		t.Fatal("锁定后的 Hold 应成功")
	}
	if k, _ := e.Held(); k != cur {
		t.Errorf("Hold 槽应换为当前方块 %v: got %v", cur, k)
	}
	if !e.active || e.cur.kind != T || e.cur.rot != 0 || e.cur.x != 3 || e.cur.y != 19 {
		t.Errorf("交换出来的 T 应处于生成位置与生成朝向: %+v", e.cur)
	}
}

// TestHoldOncePerPiece 验证两次锁定之间只能 Hold 一次，锁定后恢复可用。
func TestHoldOncePerPiece(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	if !e.Hold() {
		t.Fatal("第一次 Hold 应成功")
	}
	before := e.cur
	k, _ := e.Held()
	if e.Hold() {
		t.Error("同一块第二次 Hold 应失败")
	}
	if e.cur != before {
		t.Error("失败的 Hold 不应改变当前方块")
	}
	if k2, _ := e.Held(); k2 != k {
		t.Error("失败的 Hold 不应改变 Hold 槽")
	}
	e.HardDrop()
	e.Step(genDelay)
	if e.holdUsed {
		t.Fatal("锁定后 Hold 应恢复可用")
	}
	if !e.Hold() {
		t.Error("新方块 Hold 应成功")
	}
}

// TestHoldBlockOut 验证交换出来的方块生成位置被占时游戏结束。
func TestHoldBlockOut(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	e.Hold() // T 入槽
	e.HardDrop()
	e.Step(genDelay)  // 锁定后 Hold 恢复可用
	e.grid[19][4] = 1 // 占用 T 的生成格子
	if !e.Hold() {
		t.Fatal("Hold 动作本身成功（交换后 Block Out）")
	}
	if e.state != StateOver || e.cur.kind != T {
		t.Errorf("交换出 T 时应 Block Out: state=%v cur=%v", e.state, e.cur.kind)
	}
}

// TestGhost 验证落点计算：空棋盘、有障碍、贴墙、悬在凹槽上方。
func TestGhost(t *testing.T) {
	cases := []struct {
		name  string
		lines []string
		p     piece
		want  [4]pos
	}{
		{"空棋盘", nil, piece{kind: T, rot: 0, x: 3, y: 22}, [4]pos{{4, 38}, {3, 39}, {4, 39}, {5, 39}}},
		{"有障碍", []string{"XXXXXXXXXX", "XXXXXXXXXX", "....X.....", ".........."}, piece{kind: O, rot: 0, x: 6, y: 22}, [4]pos{{6, 36}, {7, 36}, {6, 37}, {7, 37}}},
		{"贴左墙", nil, piece{kind: I, rot: 1, x: -2, y: 20}, [4]pos{{0, 36}, {0, 37}, {0, 38}, {0, 39}}},
		{"悬在凹槽上方", []string{"XXXX.XXXXX"}, piece{kind: I, rot: 1, x: 2, y: 20}, [4]pos{{4, 36}, {4, 37}, {4, 38}, {4, 39}}},
	}
	for _, tc := range cases {
		e := testEngine(1)
		e.grid = *testLoad(tc.lines...)
		e.cur = tc.p
		e.active = true
		g, ok := e.Ghost()
		if !ok || g.kind != tc.p.kind || g.rot != tc.p.rot || g.cells() != tc.want {
			t.Errorf("%s: ghost ok=%v cells=%v want %v", tc.name, ok, g.cells(), tc.want)
		}
	}
}

// TestGhostTracksPiece 验证 Ghost 随移动、旋转实时更新，并与硬降的落点一致。
func TestGhostTracksPiece(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	g0, _ := e.Ghost()
	e.Shift(-1)
	g1, _ := e.Ghost()
	if g1.x != g0.x-1 || g1.y != g0.y {
		t.Fatalf("左移后 Ghost 应同步左移: before %+v after %+v", g0, g1)
	}
	e.Rotate(true)
	g2, _ := e.Ghost()
	if g2.rot != 1 {
		t.Fatalf("旋转后 Ghost 朝向应为 1: %+v", g2)
	}
	// 与硬降落点一致
	e.cur = g2.moved(0, -10)
	want, _ := e.Ghost()
	e.HardDrop()
	for _, c := range want.cells() {
		if e.grid[c.y][c.x] == 0 {
			t.Fatalf("硬降落点 %v 应与 Ghost 一致", c)
		}
	}
}

// TestGhostHiddenWhenOverlapping 验证 Ghost 与当前方块重合（已落地）时不显示。
func TestGhostHiddenWhenOverlapping(t *testing.T) {
	e := testGroundedT()
	if _, ok := e.Ghost(); ok {
		t.Error("已落地时 Ghost 与当前方块重合，不应显示")
	}
	e.HardDrop()
	if _, ok := e.Ghost(); ok {
		t.Error("无当前方块时不应显示 Ghost")
	}
}

// ===== Game：暂停、重开、按键映射、按钮 =====

// testGame 返回一个用于单测的 Game：固定种子、按键来自假按键表 keys、不截图。
func testGame(keys map[ebiten.Key]bool) *Game {
	g := newGame(nil, nil)
	g.seed = func() int64 { return 1 }
	g.keyHeld = func(k ebiten.Key) bool { return keys[k] }
	g.restart()
	return g
}

// frameAt 返回第 n 帧的假时刻（仅用于推进 dev 与计时）。
func frameAt(n int) time.Time { return time.Unix(0, 0).Add(time.Duration(n) * frame) }

// tap 让键 k 按下推进一帧，再松开推进一帧。
func tap(g *Game, keys map[ebiten.Key]bool, k ebiten.Key) {
	keys[k] = true
	g.update(frame, frameAt(0))
	keys[k] = false
	g.update(frame, frameAt(1))
}

// TestGamePauseFreezes 验证暂停后引擎与耗时冻结，继续后恢复。
func TestGamePauseFreezes(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	g.update(time.Second, frameAt(0))
	y := g.eng.cur.y
	if y == 19 {
		t.Fatal("1s 后方块应已下落一行")
	}
	keys[ebiten.KeyP] = true
	g.update(frame, frameAt(1))
	keys[ebiten.KeyP] = false
	if !g.paused {
		t.Fatal("按 P 后应暂停")
	}
	elapsed := g.elapsed
	g.update(5*time.Second, frameAt(2))
	g.update(5*time.Second, frameAt(3))
	if g.elapsed != elapsed || g.eng.cur.y != y || !g.eng.active {
		t.Fatalf("暂停期间引擎与耗时应冻结: elapsed %v→%v y %d→%d", elapsed, g.elapsed, y, g.eng.cur.y)
	}
	keys[ebiten.KeyP] = true
	g.update(frame, frameAt(4))
	keys[ebiten.KeyP] = false
	if g.paused {
		t.Fatal("再按 P 应继续")
	}
	g.update(time.Second, frameAt(5))
	if g.elapsed <= elapsed || g.eng.cur.y == y {
		t.Fatal("继续后引擎与耗时应恢复推进")
	}
}

// TestGameRestartResets 验证点击 [再来一局] 后分数、行数、Hold、耗时、暂停状态全部重置。
func TestGameRestartResets(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	tap(g, keys, ebiten.KeyC)     // Hold 一次
	tap(g, keys, ebiten.KeySpace) // 硬降得分
	if g.eng.score == 0 {
		t.Fatal("硬降后应有得分")
	}
	g.update(2*time.Second, frameAt(2))
	keys[ebiten.KeyP] = true
	g.update(frame, frameAt(3))
	keys[ebiten.KeyP] = false
	if !g.paused || g.elapsed == 0 {
		t.Fatal("前置条件：应已暂停且耗时非零")
	}
	g.handleClick(restartBtn.Min.X+2, restartBtn.Min.Y+2)
	if g.eng.score != 0 || g.eng.lines != 0 || g.elapsed != 0 || g.paused {
		t.Errorf("重开后应全部重置: score=%d lines=%d elapsed=%v paused=%v", g.eng.score, g.eng.lines, g.elapsed, g.paused)
	}
	if _, held := g.eng.Held(); held || !g.eng.active || g.eng.State() != StatePlaying {
		t.Errorf("重开后 Hold 应清空且有新方块: held=%v active=%v state=%v", held, g.eng.active, g.eng.State())
	}
}

// TestGameRestartKeyOnlyAfterOver 验证 Enter/R 只在游戏结束后重开。
func TestGameRestartKeyOnlyAfterOver(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	tap(g, keys, ebiten.KeySpace)
	score := g.eng.score
	g.update(time.Second, frameAt(2))
	tap(g, keys, ebiten.KeyEnter)
	if g.eng.score != score || g.elapsed == 0 {
		t.Fatal("进行中按 Enter 不应重开")
	}
	// 把方块堆到生成区，触发 Block Out
	g.eng.grid[19][4] = 1
	g.eng.grid[20][3] = 1
	g.eng.grid[20][4] = 1
	g.eng.grid[20][5] = 1
	for i := 0; i < 3 && g.eng.State() == StatePlaying; i++ {
		tap(g, keys, ebiten.KeySpace)
		g.update(genDelay, frameAt(10+i))
	}
	if g.eng.State() != StateOver {
		t.Fatalf("前置条件：应已游戏结束，state=%v", g.eng.State())
	}
	tap(g, keys, ebiten.KeyR)
	// tap 含松键后的一帧，重开后该帧已正常计时，故耗时最多一帧
	if g.eng.State() != StatePlaying || g.eng.score != 0 || g.elapsed > frame {
		t.Errorf("结束后按 R 应重开: state=%v score=%d elapsed=%v", g.eng.State(), g.eng.score, g.elapsed)
	}
}

// TestReadButtons 验证物理键到逻辑键的映射（规格第 10 节）。
func TestReadButtons(t *testing.T) {
	cases := []struct {
		keys []ebiten.Key
		want buttons
	}{
		{[]ebiten.Key{ebiten.KeyLeft}, buttons{Left: true}},
		{[]ebiten.Key{ebiten.KeyRight}, buttons{Right: true}},
		{[]ebiten.Key{ebiten.KeyDown}, buttons{Soft: true}},
		{[]ebiten.Key{ebiten.KeySpace}, buttons{HardDrop: true}},
		{[]ebiten.Key{ebiten.KeyUp}, buttons{RotCW: true}},
		{[]ebiten.Key{ebiten.KeyX}, buttons{RotCW: true}},
		{[]ebiten.Key{ebiten.KeyZ}, buttons{RotCCW: true}},
		{[]ebiten.Key{ebiten.KeyC}, buttons{Hold: true}},
		{[]ebiten.Key{ebiten.KeyShift}, buttons{Hold: true}},
		{[]ebiten.Key{ebiten.KeyP}, buttons{Pause: true}},
		{[]ebiten.Key{ebiten.KeyEscape}, buttons{Pause: true}},
		{[]ebiten.Key{ebiten.KeyEnter}, buttons{Restart: true}},
		{[]ebiten.Key{ebiten.KeyR}, buttons{Restart: true}},
	}
	for _, tc := range cases {
		keys := map[ebiten.Key]bool{}
		for _, k := range tc.keys {
			keys[k] = true
		}
		if got := testGame(keys).readButtons(); got != tc.want {
			t.Errorf("%v: got %+v want %+v", tc.keys, got, tc.want)
		}
	}
	if got := testGame(map[ebiten.Key]bool{}).readButtons(); got != (buttons{}) {
		t.Errorf("无按键时应为空: %+v", got)
	}
}

// TestGameAppliesInput 验证输入经 Game 传到引擎：右移、旋转、软降、硬降。
func TestGameAppliesInput(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	g.eng.enter(g.eng.spawnPiece(T)) // 固定当前方块为 T，保证旋转可用
	x := g.eng.cur.x
	tap(g, keys, ebiten.KeyRight)
	if g.eng.cur.x != x+1 {
		t.Errorf("→ 应右移一格: x %d→%d", x, g.eng.cur.x)
	}
	rot := g.eng.cur.rot
	tap(g, keys, ebiten.KeyX)
	if g.eng.cur.rot == rot {
		t.Error("X 应旋转")
	}
	y := g.eng.cur.y
	keys[ebiten.KeyDown] = true
	g.update(50*time.Millisecond, frameAt(0)) // 软降 1 级每 50ms 一行
	keys[ebiten.KeyDown] = false
	if g.eng.cur.y != y+1 {
		t.Errorf("按住 ↓ 50ms 应下移一行: y %d→%d", y, g.eng.cur.y)
	}
	tap(g, keys, ebiten.KeySpace)
	if g.eng.active || g.eng.score == 0 {
		t.Error("空格应硬降并得分")
	}
}

// TestGameIgnoresInputWhenOver 验证结束后按键不影响引擎，P 也不进入暂停。
func TestGameIgnoresInputWhenOver(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	g.eng.state = StateOver
	before := g.eng.cur
	tap(g, keys, ebiten.KeyRight)
	tap(g, keys, ebiten.KeyX)
	tap(g, keys, ebiten.KeySpace)
	tap(g, keys, ebiten.KeyP)
	if g.eng.cur != before || g.eng.active != true || g.paused {
		t.Errorf("结束后不应响应操作: cur=%+v→%+v paused=%v", before, g.eng.cur, g.paused)
	}
}

// TestButtonsLayout 验证两个按钮都在状态栏内、互不重叠、紧靠右侧。
func TestButtonsLayout(t *testing.T) {
	bar := image.Rect(0, boardH, screenWidth, boardH+barHeight)
	for _, r := range []image.Rectangle{pauseBtn, restartBtn} {
		if !r.In(bar) {
			t.Errorf("按钮 %v 应在状态栏 %v 内", r, bar)
		}
		if r.Dy() < 20 {
			t.Errorf("按钮 %v 过矮", r)
		}
	}
	if pauseBtn.Overlaps(restartBtn) {
		t.Errorf("按钮不应重叠: %v %v", pauseBtn, restartBtn)
	}
	if restartBtn.Max.X != screenWidth-8 {
		t.Errorf("[再来一局] 应距右边缘 8px: %v", restartBtn)
	}
	if pauseBtn.Max.X > restartBtn.Min.X {
		t.Errorf("[暂停] 应在 [再来一局] 左侧: %v %v", pauseBtn, restartBtn)
	}
}

// TestHandleClick 验证点击 [暂停] 切换暂停、点击 [再来一局] 重开、点空白处无动作。
func TestHandleClick(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	center := func(r image.Rectangle) (int, int) { return r.Min.X + r.Dx()/2, r.Min.Y + r.Dy()/2 }
	px, py := center(pauseBtn)
	rx, ry := center(restartBtn)
	g.handleClick(5, 5)
	if g.paused || g.elapsed != 0 {
		t.Error("点击空白处不应有动作")
	}
	g.handleClick(px, py)
	if !g.paused {
		t.Error("点击 [暂停] 应暂停")
	}
	g.handleClick(px, py)
	if g.paused {
		t.Error("再点 [暂停] 应继续")
	}
	tap(g, keys, ebiten.KeySpace)
	g.handleClick(rx, ry)
	if g.eng.score != 0 {
		t.Error("点击 [再来一局] 应重开")
	}
}

// TestSoftDropResetsAccumulator 验证软降开始时不继承之前正常下落的时间累计：
// 按下 ↓ 后严格按软降间隔逐行下移，不会瞬间多掉一格。
func TestSoftDropResetsAccumulator(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	e.Step(900 * time.Millisecond) // 正常速度累计 0.9s，尚不足一行
	if e.cur.y != 19 {
		t.Fatal("前置条件：正常速度 0.9s 不应下移")
	}
	e.SetSoftDrop(true)
	e.Step(50 * time.Millisecond)
	if e.cur.y != 20 {
		t.Errorf("按下软降后 50ms 应恰好下移一行: y=%d", e.cur.y)
	}
	e.SetSoftDrop(false)
	e.Step(999 * time.Millisecond) // 松开后也不继承软降期间的累计
	if e.cur.y != 20 {
		t.Errorf("松开软降后不足一行不应下移: y=%d", e.cur.y)
	}
}

// ===== Game：生成延迟期间的输入缓存 =====

// dropAndTap 先硬降当前方块，再在生成延迟期间轻按一次 k（tap 的两帧共约 33ms，
// 远小于 200ms 的生成延迟），返回推进前的引擎状态便于断言。
func dropAndTap(t *testing.T, g *Game, keys map[ebiten.Key]bool, k ebiten.Key) {
	t.Helper()
	tap(g, keys, ebiten.KeySpace)
	if g.eng.active {
		t.Fatal("前置条件：硬降后应处于生成延迟")
	}
	tap(g, keys, k)
}

// TestGameBuffersRotateDuringDelay 验证生成延迟期间按下的旋转，在新方块出现时执行。
func TestGameBuffersRotateDuringDelay(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	g.eng.enter(g.eng.spawnPiece(I)) // 第一块设为 I，保证队列下一块与旋转判定无关
	dropAndTap(t, g, keys, ebiten.KeyX)
	if g.eng.active {
		t.Fatal("轻按期间不应已生成新块")
	}
	g.update(genDelay, frameAt(2))
	if !g.eng.active || g.eng.cur.rot != 1 {
		t.Errorf("新方块出现时应已执行缓存的旋转: active=%v cur=%+v", g.eng.active, g.eng.cur)
	}
}

// TestGameBuffersHardDropDuringDelay 验证生成延迟期间按下的硬降，在新方块出现时立即执行。
func TestGameBuffersHardDropDuringDelay(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	tap(g, keys, ebiten.KeySpace)
	first := g.eng.score
	if first == 0 {
		t.Fatal("前置条件：第一次硬降应得分")
	}
	tap(g, keys, ebiten.KeySpace) // 落在生成延迟窗口内
	if g.eng.score != first {
		t.Fatal("延迟窗口内不应立即得分")
	}
	g.update(genDelay, frameAt(2))
	if g.eng.score <= first || g.eng.active {
		t.Errorf("新方块出现时应立即硬降: score %d→%d active=%v", first, g.eng.score, g.eng.active)
	}
}

// TestGameBuffersHoldDuringDelay 验证生成延迟期间按下的 Hold，对新方块执行。
func TestGameBuffersHoldDuringDelay(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	dropAndTap(t, g, keys, ebiten.KeyC)
	if _, held := g.eng.Held(); held {
		t.Fatal("延迟窗口内不应立即 Hold")
	}
	g.update(genDelay, frameAt(2))
	k, held := g.eng.Held()
	if !held || !g.eng.active || k == g.eng.cur.kind {
		t.Errorf("新方块出现时应执行 Hold: held=%v kind=%v cur=%v", held, k, g.eng.cur.kind)
	}
}

// TestGameBufferNotAppliedWhenPaused 验证暂停会丢弃缓存，继续后不补执行。
func TestGameBufferNotAppliedWhenPaused(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	dropAndTap(t, g, keys, ebiten.KeyX)
	keys[ebiten.KeyP] = true
	g.update(frame, frameAt(1))
	keys[ebiten.KeyP] = false
	g.update(genDelay, frameAt(2)) // 暂停中推进：不生成
	keys[ebiten.KeyP] = true
	g.update(frame, frameAt(3))
	keys[ebiten.KeyP] = false
	g.update(genDelay, frameAt(4)) // 继续后生成新块
	if !g.eng.active || g.eng.cur.rot != 0 {
		t.Errorf("暂停前的缓存不应在继续后执行: active=%v cur=%+v", g.eng.active, g.eng.cur)
	}
}

// TestGameBufferNotAppliedAfterRestart 验证重开会丢弃缓存。
func TestGameBufferNotAppliedAfterRestart(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	dropAndTap(t, g, keys, ebiten.KeyX)
	g.handleClick(restartBtn.Min.X+2, restartBtn.Min.Y+2)
	g.update(frame, frameAt(2))
	if !g.eng.active || g.eng.cur.rot != 0 {
		t.Errorf("重开后的新块不应执行旧缓存: cur=%+v", g.eng.cur)
	}
}

// ===== 按需重绘 =====

// TestEngineRevision 验证引擎状态版本号：不影响画面的推进不递增，
// 移动、旋转、锁定、Hold、生成新块都递增。
func TestEngineRevision(t *testing.T) {
	e := testEngine(1)
	e.enter(e.spawnPiece(T))
	rev := e.Revision()
	e.Step(100 * time.Millisecond) // 空中，未到下落时间
	if e.Revision() != rev {
		t.Error("无变化的推进不应递增版本号")
	}
	e.Shift(1)
	if e.Revision() == rev {
		t.Error("移动后应递增版本号")
	}
	rev = e.Revision()
	e.Rotate(true)
	if e.Revision() == rev {
		t.Error("旋转后应递增版本号")
	}
	rev = e.Revision()
	e.Hold()
	if e.Revision() == rev {
		t.Error("Hold 后应递增版本号")
	}
	rev = e.Revision()
	e.HardDrop()
	if e.Revision() == rev {
		t.Error("锁定后应递增版本号")
	}
	rev = e.Revision()
	e.Step(genDelay)
	if e.Revision() == rev {
		t.Error("生成新块应递增版本号")
	}
}

// TestGameDirtyDetection 验证重绘判定：开局需要画；画过之后无变化不画；
// 方块移动、耗时跳秒、暂停切换、鼠标悬停按钮、重开都会再次需要画。
func TestGameDirtyDetection(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	cur := image.Pt(0, 0)
	g.cursor = func() (int, int) { return cur.X, cur.Y }
	if !g.dirty() {
		t.Fatal("开局应需要重绘")
	}
	g.markDrawnAt(time.Now())
	if g.dirty() {
		t.Fatal("刚画完不应再次重绘")
	}
	g.update(time.Second, frameAt(0)) // 方块下落一行
	if !g.dirty() {
		t.Error("方块移动后应需要重绘")
	}
	g.markDrawnAt(time.Now())
	g.update(50*time.Millisecond, frameAt(1)) // 无变化（未到下落时间）
	if g.dirty() {
		t.Error("无变化的帧不应重绘")
	}
	// 耗时仍在同一秒内不重绘，跳到下一秒才重绘
	g.elapsed = time.Duration(g.drawn.sec)*time.Second + 900*time.Millisecond
	if g.dirty() {
		t.Error("耗时未跳秒不应重绘")
	}
	g.elapsed = time.Duration(g.drawn.sec+1) * time.Second
	if !g.dirty() {
		t.Error("耗时跳秒后应需要重绘")
	}
	g.markDrawnAt(time.Now())
	cur = image.Pt(10, 10) // 鼠标在棋盘上移动
	if g.dirty() {
		t.Error("鼠标在按钮之外移动不应重绘")
	}
	cur = image.Pt(pauseBtn.Min.X+2, pauseBtn.Min.Y+2)
	if !g.dirty() {
		t.Error("鼠标移入按钮应重绘（悬停高亮）")
	}
	g.markDrawnAt(time.Now())
	cur = image.Pt(pauseBtn.Min.X+3, pauseBtn.Min.Y+3)
	if g.dirty() {
		t.Error("鼠标在按钮内移动不应重绘")
	}
	cur = image.Pt(10, 10)
	if !g.dirty() {
		t.Error("鼠标移出按钮应重绘")
	}
	g.markDrawnAt(time.Now())
	keys[ebiten.KeyP] = true
	g.update(frame, frameAt(20))
	keys[ebiten.KeyP] = false
	if !g.dirty() {
		t.Error("暂停后应重绘")
	}
	g.markDrawnAt(time.Now())
	g.update(frame, frameAt(21))
	if g.dirty() {
		t.Error("暂停中无变化不应重绘")
	}
	g.handleClick(restartBtn.Min.X+2, restartBtn.Min.Y+2)
	if !g.dirty() {
		t.Error("重开后应重绘")
	}
}

// TestGameShouldRedraw 验证重绘限速：有变化但距上次重绘不足一帧时不画，满一帧后才画。
func TestGameShouldRedraw(t *testing.T) {
	keys := map[ebiten.Key]bool{}
	g := testGame(keys)
	g.cursor = func() (int, int) { return 0, 0 }
	now := time.Unix(0, 0)
	if !g.shouldRedraw(now) {
		t.Fatal("开局应重绘")
	}
	g.markDrawnAt(now)
	if g.shouldRedraw(now.Add(frame / 2)) {
		t.Fatal("无变化时不应重绘")
	}
	g.update(time.Second, now) // 制造一次变化
	if g.shouldRedraw(now.Add(frame / 2)) {
		t.Fatal("距上次重绘不足一帧应推迟")
	}
	if !g.shouldRedraw(now.Add(frame)) {
		t.Fatal("满一帧后应重绘")
	}
	g.markDrawnAt(now.Add(frame))
	if g.dirty() {
		t.Fatal("重绘后应不再脏")
	}
}
