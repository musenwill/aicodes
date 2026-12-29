package main

import (
	"testing"
	"time"

	"github.com/hajimehoshi/ebiten/v2"
)

// env 把 map 当作环境变量查询函数。
func env(m map[string]string) func(string) string {
	return func(k string) string { return m[k] }
}

// TestNewDevDisabled 验证未设置任何 TETRIS_* 变量时功能全部关闭。
func TestNewDevDisabled(t *testing.T) {
	d, err := newDev(env(nil))
	if err != nil {
		t.Fatal(err)
	}
	if _, fixed := d.Seed(); fixed {
		t.Error("未设置 TETRIS_SEED 时不应固定种子")
	}
	if d.dumpAt() != 0 {
		t.Error("未设置 TETRIS_DUMP 时不应截图")
	}
	if d.keyHeld(ebiten.KeyP) {
		t.Error("未设置 TETRIS_KEYS 时不应注入按键")
	}
}

// TestDevSeed 验证 TETRIS_SEED 的解析与缺省。
func TestDevSeed(t *testing.T) {
	d, _ := newDev(env(map[string]string{"TETRIS_SEED": "42"}))
	if s, fixed := d.Seed(); !fixed || s != 42 {
		t.Errorf("应固定种子 42: got %d %v", s, fixed)
	}
	if _, err := newDev(env(map[string]string{"TETRIS_SEED": "abc"})); err == nil {
		t.Error("非法种子应报错")
	}
}

// TestParseKeys 验证 TETRIS_KEYS 的格式：name@起始毫秒[~持续毫秒]，空白分隔。
func TestParseKeys(t *testing.T) {
	cases := []struct {
		in      string
		want    []keyPress
		wantErr bool
	}{
		{in: "", want: nil},
		{in: "p@600", want: []keyPress{{ebiten.KeyP, 600 * time.Millisecond, defaultHold}}},
		{in: "space@300 space@380 space@460", want: []keyPress{
			{ebiten.KeySpace, 300 * time.Millisecond, defaultHold},
			{ebiten.KeySpace, 380 * time.Millisecond, defaultHold},
			{ebiten.KeySpace, 460 * time.Millisecond, defaultHold},
		}},
		{in: "  left@100~500\n\r\tUP@700 ", want: []keyPress{
			{ebiten.KeyLeft, 100 * time.Millisecond, 500 * time.Millisecond},
			{ebiten.KeyUp, 700 * time.Millisecond, defaultHold},
		}},
		{in: "shift@10 c@20 z@30 x@40 enter@50 esc@60 r@70 down@80 right@90", want: []keyPress{
			{ebiten.KeyShift, 10 * time.Millisecond, defaultHold},
			{ebiten.KeyC, 20 * time.Millisecond, defaultHold},
			{ebiten.KeyZ, 30 * time.Millisecond, defaultHold},
			{ebiten.KeyX, 40 * time.Millisecond, defaultHold},
			{ebiten.KeyEnter, 50 * time.Millisecond, defaultHold},
			{ebiten.KeyEscape, 60 * time.Millisecond, defaultHold},
			{ebiten.KeyR, 70 * time.Millisecond, defaultHold},
			{ebiten.KeyDown, 80 * time.Millisecond, defaultHold},
			{ebiten.KeyRight, 90 * time.Millisecond, defaultHold},
		}},
		{in: "foo@10", wantErr: true},
		{in: "p@", wantErr: true},
		{in: "p", wantErr: true},
		{in: "p@10~", wantErr: true},
		{in: "p@x", wantErr: true},
	}
	for _, tc := range cases {
		got, err := parseKeys(tc.in)
		if tc.wantErr {
			if err == nil {
				t.Errorf("%q: 应报错", tc.in)
			}
			continue
		}
		if err != nil {
			t.Errorf("%q: %v", tc.in, err)
			continue
		}
		if len(got) != len(tc.want) {
			t.Errorf("%q: 数量 got %d want %d", tc.in, len(got), len(tc.want))
			continue
		}
		for i := range got {
			if got[i] != tc.want[i] {
				t.Errorf("%q[%d]: got %+v want %+v", tc.in, i, got[i], tc.want[i])
			}
		}
	}
}

// TestDevDumpAt 验证截图时刻：默认启动 1.5s 后；注入按键更晚时在其结束后 0.3s。
func TestDevDumpAt(t *testing.T) {
	cases := []struct {
		keys string
		want time.Duration
	}{
		{"", 1500 * time.Millisecond},
		{"p@600", 1500 * time.Millisecond},
		{"p@2000", 2330 * time.Millisecond},
		{"left@100~1400", 1800 * time.Millisecond},
	}
	for _, tc := range cases {
		d, err := newDev(env(map[string]string{"TETRIS_DUMP": "/tmp/x.png", "TETRIS_KEYS": tc.keys}))
		if err != nil {
			t.Fatal(err)
		}
		if got := d.dumpAt(); got != tc.want {
			t.Errorf("keys=%q: 截图时刻 got %v want %v", tc.keys, got, tc.want)
		}
	}
}

// TestDevKeyHeld 验证按键注入时刻表：按 name@起始[~持续] 生效，其他时间与其他键不受影响。
func TestDevKeyHeld(t *testing.T) {
	d, _ := newDev(env(map[string]string{"TETRIS_KEYS": "p@600~100 space@2000"}))
	start := time.Now()
	d.Step(start, false)
	cases := []struct {
		elapsed time.Duration
		key     ebiten.Key
		want    bool
	}{
		{599 * time.Millisecond, ebiten.KeyP, false},
		{600 * time.Millisecond, ebiten.KeyP, true},
		{699 * time.Millisecond, ebiten.KeyP, true},
		{700 * time.Millisecond, ebiten.KeyP, false},
		{650 * time.Millisecond, ebiten.KeySpace, false},
		{2000 * time.Millisecond, ebiten.KeySpace, true},
		{2000*time.Millisecond + defaultHold, ebiten.KeySpace, false},
	}
	for _, tc := range cases {
		d.Step(start.Add(tc.elapsed), false)
		if got := d.keyHeld(tc.key); got != tc.want {
			t.Errorf("%v 时 %v: got %v want %v", tc.elapsed, tc.key, got, tc.want)
		}
	}
}

// TestDevStepCaptureAndQuit 验证到达截图时刻后请求截图，截图完成后请求退出。
func TestDevStepCaptureAndQuit(t *testing.T) {
	d, _ := newDev(env(map[string]string{"TETRIS_DUMP": "/tmp/x.png"}))
	start := time.Now()
	if d.Step(start, false) {
		t.Fatal("首帧不应退出")
	}
	if d.Step(start.Add(1499*time.Millisecond), false) || d.capture {
		t.Fatal("1.499s 时不应请求截图")
	}
	if d.Step(start.Add(1500*time.Millisecond), false) || !d.capture {
		t.Fatal("1.5s 时应请求截图但尚未退出")
	}
	d.markCaptured()
	if !d.Step(start.Add(2*time.Second), false) {
		t.Fatal("截图完成后应请求退出")
	}
}
