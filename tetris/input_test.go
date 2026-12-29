package main

import (
	"testing"
	"time"
)

// frame 是测试用的一帧时长（60 TPS）。
var frame = time.Second / 60

// idle 是连发延迟内"不动"的帧数：按下当帧立即移动，之后 17 帧不动，第 18 帧起连发。
const idle = 17

// run 按下给定按键推进一帧，返回本帧操作。
func run(in *Input, b buttons) actions { return in.Update(b, frame) }

// idleFrames 持续按住 b 推进，直到出现一次移动，返回期间无移动的帧数。
func idleFrames(in *Input, b buttons) int {
	for n := 0; n < 100; n++ {
		if run(in, b).Shift != 0 {
			return n
		}
	}
	return -1
}

// TestInputTapMovesOnce 验证按下瞬间移动一格，持续按住不足延迟时间不再移动，松开即停。
func TestInputTapMovesOnce(t *testing.T) {
	in := &Input{}
	left := buttons{Left: true}
	if a := run(in, left); a.Shift != -1 {
		t.Fatalf("按下瞬间应左移一格: %+v", a)
	}
	for i := 0; i < 10; i++ { // 10 帧 ≈ 167ms
		if a := run(in, left); a.Shift != 0 {
			t.Fatalf("第 %d 帧不应移动: %+v", i, a)
		}
	}
	if a := run(in, buttons{}); a.Shift != 0 {
		t.Fatalf("松开后不应移动: %+v", a)
	}
	if a := run(in, left); a.Shift != -1 {
		t.Fatalf("再次按下应再移动一格: %+v", a)
	}
}

// TestInputAutoRepeatAfterDelay 验证按住约 0.3s 后每帧移动一格。
func TestInputAutoRepeatAfterDelay(t *testing.T) {
	for _, tc := range []struct {
		dir int
		b   buttons
	}{{-1, buttons{Left: true}}, {1, buttons{Right: true}}} {
		in := &Input{}
		if a := run(in, tc.b); a.Shift != tc.dir {
			t.Fatalf("按下瞬间应移动: %+v", a)
		}
		if n := idleFrames(in, tc.b); n != idle {
			t.Errorf("延迟期内应不动 %d 帧: got %d", idle, n)
		}
		for f := 0; f < 10; f++ {
			if a := run(in, tc.b); a.Shift != tc.dir {
				t.Errorf("延迟结束后每帧都应移动，第 %d 帧: %+v", f, a)
			}
		}
	}
}

// TestInputOppositeDuringRepeat 验证连发期间按下反方向：立即向新方向移动一格并重新延迟。
func TestInputOppositeDuringRepeat(t *testing.T) {
	in := &Input{}
	run(in, buttons{Left: true})
	idleFrames(in, buttons{Left: true}) // 左键进入连发
	both := buttons{Left: true, Right: true}
	if a := run(in, both); a.Shift != 1 {
		t.Fatalf("按下右键的瞬间应右移一格: %+v", a)
	}
	if n := idleFrames(in, both); n != idle {
		t.Errorf("换向后应重新延迟 %d 帧: got %d", idle, n)
	}
	if a := run(in, both); a.Shift != 1 {
		t.Fatalf("延迟结束后应向右连发: %+v", a)
	}
}

// TestInputReleaseOneReturnsToOther 验证松开一键后，仍按住的方向以延迟重新开始，不立即移动。
func TestInputReleaseOneReturnsToOther(t *testing.T) {
	in := &Input{}
	run(in, buttons{Left: true, Right: true})
	idleFrames(in, buttons{Left: true, Right: true}) // 右键连发中
	if a := run(in, buttons{Left: true}); a.Shift != 0 {
		t.Fatalf("松开右键的瞬间不应移动: %+v", a)
	}
	if n := idleFrames(in, buttons{Left: true}); n != idle {
		t.Errorf("回到左键应重新延迟 %d 帧: got %d", idle, n)
	}
	if a := run(in, buttons{Left: true}); a.Shift != -1 {
		t.Fatalf("延迟结束后应向左连发: %+v", a)
	}
}

// TestInputOneShotNoRepeat 验证旋转、硬降、Hold、暂停、重开只在按下的瞬间触发一次。
func TestInputOneShotNoRepeat(t *testing.T) {
	in := &Input{}
	b := buttons{RotCW: true, RotCCW: true, HardDrop: true, Hold: true, Pause: true, Restart: true}
	count := map[string]int{}
	for f := 0; f < 30; f++ {
		a := run(in, b)
		for name, on := range map[string]bool{
			"RotCW": a.RotCW, "RotCCW": a.RotCCW, "HardDrop": a.HardDrop,
			"Hold": a.Hold, "Pause": a.Pause, "Restart": a.Restart,
		} {
			if on {
				count[name]++
			}
		}
	}
	if len(count) != 6 {
		t.Errorf("应有 6 种单发操作被触发: got %v", count)
	}
	for name, n := range count {
		if n != 1 {
			t.Errorf("%s 按住 30 帧应只触发 1 次: got %d", name, n)
		}
	}
}

// TestInputSoftFollowsKey 验证软降标记与按键按住状态一致。
func TestInputSoftFollowsKey(t *testing.T) {
	in := &Input{}
	if a := run(in, buttons{Soft: true}); !a.Soft {
		t.Error("按下 ↓ 应置软降")
	}
	if a := run(in, buttons{Soft: true}); !a.Soft {
		t.Error("持续按住 ↓ 应保持软降")
	}
	if a := run(in, buttons{}); a.Soft {
		t.Error("松开 ↓ 应取消软降")
	}
}

// TestInputResetClearsHeldState 验证 Reset 清空按住状态：重置后仍按住的键被视为新的按下。
func TestInputResetClearsHeldState(t *testing.T) {
	in := &Input{}
	left := buttons{Left: true}
	run(in, left)
	idleFrames(in, left) // 连发中
	in.Reset()
	if a := run(in, left); a.Shift != -1 {
		t.Fatalf("重置后仍按住的键应视为新按下，移动一格: %+v", a)
	}
	if n := idleFrames(in, left); n != idle {
		t.Errorf("重置后应重新延迟 %d 帧: got %d", idle, n)
	}
}

// TestInputBothPressedSameFrame 验证两键同帧按下时只移动一格，以右键为准。
func TestInputBothPressedSameFrame(t *testing.T) {
	in := &Input{}
	if a := run(in, buttons{Left: true, Right: true}); a.Shift != 1 {
		t.Fatalf("同帧按下两键应只移动一格且以右键为准: %+v", a)
	}
}
