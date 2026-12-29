// render 负责绘制：棋盘、侧栏、状态栏、按钮、覆盖层，以及字体加载。
package main

import (
	"bytes"
	"fmt"
	"image"
	"image/color"
	"os"
	"strings"

	"github.com/hajimehoshi/ebiten/v2"
	textv2 "github.com/hajimehoshi/ebiten/v2/text/v2"
	"github.com/hajimehoshi/ebiten/v2/vector"
)

// ===== 布局与窗口常量 =====

// 窗口固定 430x600：左侧棋盘 280x560（10x20 格，每格 28px），右侧信息栏 150px，
// 底部状态栏 40px；大小固定不可调整（规格第 39~42 条）。
const (
	cell      = 28 // 棋盘格子边长
	boardW    = cols * cell
	boardH    = 20 * cell
	panelW    = 150
	barHeight = 40

	screenWidth  = boardW + panelW    // 430
	screenHeight = boardH + barHeight // 600

	miniCell = cell / 2 // 侧栏 Hold / Next 预览的半尺寸格子
)

// blockMargin 是方块相对格子边缘的留白，形成格线缝隙。
const blockMargin = 2

// 状态栏按钮（命中判断与绘制共用同一张表），从右向左排列在状态栏右侧。
var (
	restartBtn = image.Rect(screenWidth-8-84, boardH+6, screenWidth-8, boardH+barHeight-6)           // [再来一局]
	pauseBtn   = image.Rect(restartBtn.Min.X-8-56, boardH+6, restartBtn.Min.X-8, boardH+barHeight-6) // [暂停]
)

// ===== 渲染样式 =====

// 界面配色（与 puzzle 一致）。
var (
	bgColor   = color.RGBA{0x16, 0x21, 0x2e, 0xff}
	wellColor = color.RGBA{0x0d, 0x14, 0x1d, 0xff}
	gridColor = color.RGBA{0x1f, 0x2a, 0x38, 0xff}
	barColor  = color.RGBA{0x0f, 0x17, 0x21, 0xff}
	sepColor  = color.RGBA{0x2c, 0x3d, 0x51, 0xff}
	textColor = color.RGBA{0xd8, 0xe2, 0xec, 0xff}

	btnColor    = color.RGBA{0x2e, 0x75, 0xc8, 0xff}
	btnHotColor = color.RGBA{0x46, 0x92, 0xe6, 0xff}

	overlayColor = color.RGBA{0x00, 0x00, 0x00, 0xb0}
)

// kindColors 是七种方块的标准配色（规格第 2 条）：I 浅蓝、O 黄、T 紫、S 绿、Z 红、J 蓝、L 橙。
var kindColors = [kindCount]color.RGBA{
	I: {0x00, 0xf0, 0xf0, 0xff},
	O: {0xf0, 0xf0, 0x00, 0xff},
	T: {0xa0, 0x00, 0xf0, 0xff},
	S: {0x00, 0xf0, 0x00, 0xff},
	Z: {0xf0, 0x00, 0x00, 0xff},
	J: {0x00, 0x00, 0xf0, 0xff},
	L: {0xf0, 0xa0, 0x00, 0xff},
}

// ===== 棋盘 =====

// drawBoard 绘制棋盘底色、网格、已锁定方块、Ghost 与当前方块（隐藏区部分不绘制）。
func (g *Game) drawBoard(screen *ebiten.Image) {
	vector.DrawFilledRect(screen, 0, 0, boardW, boardH, wellColor, false)
	for i := 1; i < cols; i++ {
		vector.DrawFilledRect(screen, float32(i*cell), 0, 1, boardH, gridColor, false)
	}
	for i := 1; i < 20; i++ {
		vector.DrawFilledRect(screen, 0, float32(i*cell), boardW, 1, gridColor, false)
	}

	for y := skyY; y < rows; y++ {
		for x := 0; x < cols; x++ {
			if c := g.eng.Cell(x, y); c != 0 {
				drawBlock(screen, cellRect(x, y), kindColors[c-1])
			}
		}
	}
	if p, ok := g.eng.Ghost(); ok {
		for _, c := range p.cells() {
			if c.y >= skyY {
				drawGhost(screen, cellRect(c.x, c.y), kindColors[p.kind])
			}
		}
	}
	if p, ok := g.eng.Current(); ok {
		for _, c := range p.cells() {
			if c.y >= skyY {
				drawBlock(screen, cellRect(c.x, c.y), kindColors[p.kind])
			}
		}
	}
	// Skyline：可见区顶部那条线
	vector.DrawFilledRect(screen, 0, 0, boardW, 2, sepColor, false)
}

// cellRect 返回格子 (x, y) 的像素矩形（仅可见区内的格子会被绘制）。
func cellRect(x, y int) image.Rectangle {
	return image.Rect(x*cell, (y-skyY)*cell, (x+1)*cell, (y-skyY+1)*cell)
}

// drawBlock 在格子矩形 r 内绘制一个实心方块：留白后填充，暗一档描边，左上一道高光。
func drawBlock(dst *ebiten.Image, r image.Rectangle, col color.RGBA) {
	x, y := float32(r.Min.X+blockMargin), float32(r.Min.Y+blockMargin)
	w := float32(r.Dx() - 2*blockMargin)
	vector.DrawFilledRect(dst, x, y, w, w, col, true)
	vector.StrokeRect(dst, x, y, w, w, 2, dimColor(col), true)
	vector.StrokeLine(dst, x+1.5, y+w-1.5, x+1.5, y+1.5, 2, lightColor(col), true)
	vector.StrokeLine(dst, x+1.5, y+1.5, x+w-1.5, y+1.5, 2, lightColor(col), true)
}

// drawGhost 在格子矩形 r 内绘制空心轮廓的落点标记。
func drawGhost(dst *ebiten.Image, r image.Rectangle, col color.RGBA) {
	x, y := float32(r.Min.X+blockMargin), float32(r.Min.Y+blockMargin)
	w := float32(r.Dx() - 2*blockMargin)
	vector.StrokeRect(dst, x+1, y+1, w-2, w-2, 2, col, true)
}

// drawMiniPiece 以半尺寸在中心 (cx, cy) 绘制方块 k 的生成朝向，用于 Hold / Next 预览。
func drawMiniPiece(dst *ebiten.Image, k Kind, cx, cy float32) {
	cells := shapes[k][0]
	minX, maxX, minY, maxY := cells[0].x, cells[0].x, cells[0].y, cells[0].y
	for _, c := range cells {
		minX, maxX = min(minX, c.x), max(maxX, c.x)
		minY, maxY = min(minY, c.y), max(maxY, c.y)
	}
	// 按实际占用范围居中
	ox := cx - float32(maxX-minX+1)*miniCell/2
	oy := cy - float32(maxY-minY+1)*miniCell/2
	s := float32(miniCell)
	for _, c := range cells {
		x := ox + float32(c.x-minX)*s
		y := oy + float32(c.y-minY)*s
		vector.DrawFilledRect(dst, x+1, y+1, s-2, s-2, kindColors[k], true)
		vector.StrokeRect(dst, x+1, y+1, s-2, s-2, 1.5, dimColor(kindColors[k]), true)
	}
}

// ===== 侧栏 =====

// drawPanel 绘制右侧信息栏：HOLD、NEXT×3、分数、行数、等级。
func (g *Game) drawPanel(screen *ebiten.Image) {
	vector.DrawFilledRect(screen, boardW, 0, panelW, boardH, bgColor, false)
	vector.DrawFilledRect(screen, boardW, 0, 2, boardH, sepColor, false) // 分隔线
	cx := float32(boardW + panelW/2)

	drawText(screen, "HOLD", g.fonts.ui, textv2.AlignStart, boardW+10, 18, textColor)
	if k, ok := g.eng.Held(); ok {
		drawMiniPiece(screen, k, cx, 48)
	} else {
		vector.StrokeRect(screen, cx-28, 34, 56, 28, 1, sepColor, true)
	}

	drawText(screen, "NEXT", g.fonts.ui, textv2.AlignStart, boardW+10, 92, textColor)
	for i, k := range g.eng.Next() {
		drawMiniPiece(screen, k, cx, float32(122+i*50))
	}

	stats := []struct {
		label, value string
	}{
		{"分数", fmt.Sprintf("%d", g.eng.Score())},
		{"行数", fmt.Sprintf("%d", g.eng.Lines())},
		{"等级", fmt.Sprintf("%d", g.eng.Level())},
	}
	for i, s := range stats {
		cy := float64(boardH - 100 + i*30)
		drawText(screen, s.label, g.fonts.ui, textv2.AlignStart, boardW+10, cy, textColor)
		drawText(screen, s.value, g.fonts.ui, textv2.AlignEnd, screenWidth-10, cy, color.White)
	}
}

// ===== 状态栏 =====

// drawStatusBar 绘制底部状态栏：耗时与两个按钮（暂停中按钮文字变为"继续"）。
func (g *Game) drawStatusBar(screen *ebiten.Image) {
	vector.DrawFilledRect(screen, 0, boardH, screenWidth, barHeight, barColor, false)
	vector.DrawFilledRect(screen, 0, boardH, screenWidth, 2, sepColor, false) // 分隔线

	msg := fmt.Sprintf("耗时 %d s", int(g.elapsed.Seconds()))
	drawText(screen, msg, g.fonts.ui, textv2.AlignStart, 10, boardH+barHeight/2, textColor)

	pauseLabel := "暂停"
	if g.paused {
		pauseLabel = "继续"
	}
	drawButton(screen, pauseBtn, pauseLabel, g.fonts.ui)
	drawButton(screen, restartBtn, "再来一局", g.fonts.ui)
}

// drawButton 绘制一个小按钮（鼠标悬停时高亮），文本用 face 渲染。
func drawButton(screen *ebiten.Image, r image.Rectangle, label string, face textv2.Face) {
	mx, my := ebiten.CursorPosition()
	col := btnColor
	if image.Pt(mx, my).In(r) {
		col = btnHotColor
	}
	vector.DrawFilledRect(screen, float32(r.Min.X), float32(r.Min.Y),
		float32(r.Dx()), float32(r.Dy()), col, true)
	drawText(screen, label, face, textv2.AlignCenter,
		float64(r.Min.X+r.Dx()/2), float64(r.Min.Y+r.Dy()/2), color.White)
}

// ===== 覆盖层 =====

// drawOverlay 在暂停或结束时覆盖棋盘并显示提示。
func (g *Game) drawOverlay(screen *ebiten.Image) {
	var title string
	var lines []string
	switch {
	case g.paused:
		title, lines = "已暂停", []string{"按 P 或 Esc 继续"}
	case g.eng.State() == StateOver:
		title, lines = "游戏结束", []string{fmt.Sprintf("得分 %d", g.eng.Score()), "按 Enter 再来一局"}
	case g.eng.State() == StateCompleted:
		title, lines = "通关", []string{fmt.Sprintf("得分 %d", g.eng.Score()), "按 Enter 再来一局"}
	default:
		return
	}
	vector.DrawFilledRect(screen, 0, 0, boardW, boardH, overlayColor, false)
	cx := float64(boardW / 2)
	drawText(screen, title, g.fonts.title, textv2.AlignCenter, cx, boardH/2-30, color.White)
	for i, s := range lines {
		drawText(screen, s, g.fonts.ui, textv2.AlignCenter, cx, float64(boardH/2+10+i*26), textColor)
	}
}

// ===== 文本绘制 =====

// drawText 在指定位置绘制文本：水平方向按 hAlign 对齐（x 为该对齐边的坐标），
// 垂直方向以 cy 为中心。
func drawText(dst *ebiten.Image, s string, face textv2.Face, hAlign textv2.Align, x, cy float64, clr color.Color) {
	op := &textv2.DrawOptions{}
	op.PrimaryAlign = hAlign
	op.SecondaryAlign = textv2.AlignCenter
	op.GeoM.Translate(x, cy)
	op.ColorScale.ScaleWithColor(clr)
	textv2.Draw(dst, s, face, op)
}

// ===== 颜色工具 =====

// dimColor 返回颜色的暗化版本（各通道 × 3/4），用作方块描边。
func dimColor(c color.RGBA) color.RGBA {
	return color.RGBA{c.R * 3 / 4, c.G * 3 / 4, c.B * 3 / 4, 0xff}
}

// lightColor 返回颜色的亮化版本（向白色靠拢 1/3），用作方块高光。
func lightColor(c color.RGBA) color.RGBA {
	return color.RGBA{c.R + (0xff-c.R)/3, c.G + (0xff-c.G)/3, c.B + (0xff-c.B)/3, 0xff}
}

// ===== 字体 =====

// fontSet 是渲染所需的字体集：界面文本 face（常规）与覆盖层标题 face（粗体）。
type fontSet struct {
	ui    *textv2.GoTextFace // 标签、数字、按钮、提示
	title *textv2.GoTextFace // 覆盖层标题
}

const (
	uiFontSize    = 15
	titleFontSize = 24
)

// 候选字体文件按优先级排列：标题用 Bold、界面文本用 Regular，缺失时兜底到另一组。
// 同时覆盖 Linux 与 Windows 的常见字体路径（与 puzzle 一致）。
var boldFontCandidates = []string{
	"/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc",
	"/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
	`C:\Windows\Fonts\msyhbd.ttc`,
}

var regularFontCandidates = []string{
	"/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
	"/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
	`C:\Windows\Fonts\msyh.ttc`,
	`C:\Windows\Fonts\simhei.ttf`,
}

// loadFonts 加载渲染所需的中文字体（运行时从系统字体目录读取）。
func loadFonts() (*fontSet, error) {
	titleSrc := loadFontSource(boldFontCandidates)
	if titleSrc == nil {
		titleSrc = loadFontSource(regularFontCandidates)
	}
	uiSrc := loadFontSource(regularFontCandidates)
	if uiSrc == nil {
		uiSrc = titleSrc
	}
	if titleSrc == nil || uiSrc == nil {
		return nil, fmt.Errorf("未找到可用的中文字体（Bold 候选 %v；Regular 候选 %v）",
			boldFontCandidates, regularFontCandidates)
	}
	return &fontSet{
		ui:    &textv2.GoTextFace{Source: uiSrc, Size: uiFontSize},
		title: &textv2.GoTextFace{Source: titleSrc, Size: titleFontSize},
	}, nil
}

// loadFontSource 依次尝试字体文件，优先返回简体（SC）face。TTC 集合与单个 TTF 均支持。
func loadFontSource(paths []string) *textv2.GoTextFaceSource {
	for _, p := range paths {
		data, err := os.ReadFile(p)
		if err != nil {
			continue
		}
		if srcs, err := textv2.NewGoTextFaceSourcesFromCollection(bytes.NewReader(data)); err == nil && len(srcs) > 0 {
			for _, s := range srcs {
				if strings.Contains(s.Metadata().Family, "SC") {
					return s
				}
			}
			return srcs[0]
		}
		if src, err := textv2.NewGoTextFaceSource(bytes.NewReader(data)); err == nil {
			return src
		}
	}
	return nil
}
