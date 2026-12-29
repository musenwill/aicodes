// input 是键盘输入状态机：把每帧的逻辑按键快照翻译成对引擎的操作，并实现
// 横移连发（规范 §5.2）。它不 import ebiten：物理键到逻辑键的映射由 main.go 完成，
// 开发辅助通过替换按键查询函数注入按键，输入层并不知情。
package main

import "time"

// dasDelay 是横移连发的起始延迟：按下立即移动一格，持续按住满此时长后每帧移动一格
// （规范 §5.2：约 0.3 秒，之后约 0.5 秒可横穿棋盘）。
const dasDelay = 300 * time.Millisecond

// buttons 是一帧内各逻辑按键的按住状态。
type buttons struct {
	Left, Right, Soft                             bool // 按住生效
	RotCW, RotCCW, HardDrop, Hold, Pause, Restart bool // 按下瞬间生效，无连发
}

// actions 是输入状态机在一帧内产生的操作。
type actions struct {
	Shift                                         int  // 本帧横移格数：-1、0、+1
	Soft                                          bool // 软降是否按住
	RotCW, RotCCW, HardDrop, Hold, Pause, Restart bool // 按下瞬间为 true
}

// Input 是键盘状态机：记录上一帧的按键快照以识别"按下瞬间"，并维护连发方向与计时。
type Input struct {
	prev buttons
	dir  int           // 当前连发方向：-1、0、+1
	wait time.Duration // 当前方向持续按住的时间
}

// Update 根据本帧按键快照 b 与帧时长 dt 产生本帧操作。
func (in *Input) Update(b buttons, dt time.Duration) actions {
	var a actions
	a.Soft = b.Soft
	a.RotCW = b.RotCW && !in.prev.RotCW
	a.RotCCW = b.RotCCW && !in.prev.RotCCW
	a.HardDrop = b.HardDrop && !in.prev.HardDrop
	a.Hold = b.Hold && !in.prev.Hold
	a.Pause = b.Pause && !in.prev.Pause
	a.Restart = b.Restart && !in.prev.Restart

	// 新按下：立即移动一格并重新计时。两键同帧按下时以右键为准。
	switch {
	case b.Right && !in.prev.Right:
		in.dir, in.wait, a.Shift = 1, 0, 1
	case b.Left && !in.prev.Left:
		in.dir, in.wait, a.Shift = -1, 0, -1
	}
	// 当前方向的键松开：另一键仍按住则换向并重新计时（不立即移动），否则停止。
	if in.dir == -1 && !b.Left {
		in.dir, in.wait = boolToInt(b.Right), 0
	} else if in.dir == 1 && !b.Right {
		in.dir, in.wait = -boolToInt(b.Left), 0
	}
	if in.dir != 0 {
		in.wait += dt
		if in.wait >= dasDelay && a.Shift == 0 {
			a.Shift = in.dir
		}
	}
	in.prev = b
	return a
}

// Reset 清空按住状态（暂停时调用）：之后仍按住的键会被视为新的按下。
func (in *Input) Reset() {
	in.prev = buttons{}
	in.dir, in.wait = 0, 0
}

// boolToInt 把布尔值转为 0/1。
func boolToInt(b bool) int {
	if b {
		return 1
	}
	return 0
}
