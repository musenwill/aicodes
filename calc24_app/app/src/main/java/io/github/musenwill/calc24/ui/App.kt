package io.github.musenwill.calc24.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.musenwill.calc24.GameViewModel
import io.github.musenwill.calc24.UiState

// Layout constants of promote.md 5.7.
private val ContentMaxWidth = 600.dp
private val HandPadding = 16.dp
private val TileGap = 12.dp
private val TileMaxSide = 96.dp
private val KeypadRows = listOf(listOf(1, 2, 3, 4), listOf(5, 6, 7, 8), listOf(9, 10, 11, 12))

/** Single-line text that shrinks to fit its container instead of wrapping or clipping (promote.md 5.3). */
@Composable
private fun AutoSizeText(
    text: String,
    modifier: Modifier = Modifier,
    maxFontSize: TextUnit,
    style: TextStyle = TextStyle.Default,
    color: Color = Color.Unspecified,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.merge(TextStyle(color = color)),
        autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = maxFontSize),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
    )
}

/** Tile side for the available width: (width - margins - gaps) / 4, capped, never below zero. */
private fun tileSideFor(width: Dp): Dp =
    ((width - HandPadding * 2 - TileGap * 3) / 4).coerceAtMost(TileMaxSide).coerceAtLeast(0.dp)

/** A tile's digits take 45% of its side; converted through the density so it stays inside the tile. */
@Composable
private fun tileFontSize(side: Dp): TextUnit = with(LocalDensity.current) { (side * 0.45f).toSp() }

@Composable
fun Calc24App(viewModel: GameViewModel) {
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val answers = remember(state.hand, state.answerVisible) {
        if (state.answerVisible) viewModel.answers() else emptyList()
    }
    Calc24Screen(
        state = state,
        answers = answers,
        onSwitchHand = viewModel::switchHand,
        onOpenSheet = viewModel::openSheet,
        onShowAnswers = viewModel::showAnswers,
        onHideAnswers = viewModel::hideAnswers,
        onDigit = viewModel::pressDigit,
        onBackspace = viewModel::backspace,
        onClearInput = viewModel::clearInput,
        onSubmit = viewModel::submitSheet,
        onCloseSheet = viewModel::closeSheet,
    )
}

/** The whole app: the main screen (hand, buttons, answers) plus the input sheet when it is open. */
@Composable
fun Calc24Screen(
    state: UiState,
    answers: List<String>,
    onSwitchHand: () -> Unit,
    onOpenSheet: () -> Unit,
    onShowAnswers: () -> Unit,
    onHideAnswers: () -> Unit,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onClearInput: () -> Unit,
    onSubmit: () -> Unit,
    onCloseSheet: () -> Unit,
) {
    Calc24Theme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val width = minOf(maxWidth, ContentMaxWidth)
                val tile = tileSideFor(width)
                Column(Modifier.width(width).fillMaxHeight().safeDrawingPadding()) {
                    HandRow(Modifier.padding(top = 24.dp), state.hand, tile)
                    ActionRow(
                        Modifier.padding(start = HandPadding, end = HandPadding, top = 24.dp, bottom = 16.dp),
                        answerVisible = state.answerVisible,
                        onSwitchHand = onSwitchHand,
                        onOpenSheet = onOpenSheet,
                        onShowAnswers = onShowAnswers,
                        onHideAnswers = onHideAnswers,
                    )
                    HorizontalDivider()
                    AnswerArea(Modifier.weight(1f), state.hand, answers, state.answerVisible)
                }
                InputSheet(state, tile, onDigit, onBackspace, onClearInput, onSubmit, onCloseSheet)
            }
        }
    }
}

// --- 题面区 ---

@Composable
private fun HandRow(modifier: Modifier, hand: List<Int>, tile: Dp) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TileGap, Alignment.CenterHorizontally),
    ) {
        hand.forEachIndexed { i, n ->
            Tile(tile) {
                AutoSizeText(
                    text = "$n",
                    modifier = Modifier.testTag("tile-$i"),
                    maxFontSize = tileFontSize(tile),
                    style = TextStyle(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Tile(side: Dp, highlighted: Boolean = false, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val outline = if (highlighted) {
        Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape)
    } else {
        Modifier
    }
    Surface(
        modifier = Modifier.size(side).then(outline),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Box(Modifier.fillMaxSize().padding(4.dp), contentAlignment = Alignment.Center) { content() }
    }
}

// --- 按钮区 ---

@Composable
private fun ActionRow(
    modifier: Modifier,
    answerVisible: Boolean,
    onSwitchHand: () -> Unit,
    onOpenSheet: () -> Unit,
    onShowAnswers: () -> Unit,
    onHideAnswers: () -> Unit,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val buttonModifier = Modifier.weight(1f).heightIn(min = 48.dp)
        val padding = PaddingValues(horizontal = 4.dp)
        OutlinedButton(onClick = onSwitchHand, modifier = buttonModifier, contentPadding = padding) { ButtonLabel("切换题目") }
        OutlinedButton(onClick = onOpenSheet, modifier = buttonModifier, contentPadding = padding) { ButtonLabel("我来出题") }
        // One toggle button: the label follows the answer area (promote.md 6.5).
        if (answerVisible) {
            Button(onClick = onHideAnswers, modifier = buttonModifier, contentPadding = padding) { ButtonLabel("隐藏答案") }
        } else {
            Button(onClick = onShowAnswers, modifier = buttonModifier, contentPadding = padding) { ButtonLabel("查看答案") }
        }
    }
}

@Composable
private fun ButtonLabel(text: String) {
    AutoSizeText(text, maxFontSize = 14.sp, style = MaterialTheme.typography.labelLarge, color = LocalContentColor.current)
}

// --- 答案区 ---

@Composable
private fun AnswerArea(modifier: Modifier, hand: List<Int>, answers: List<String>, visible: Boolean) {
    val scroll = rememberScrollState()
    // Back to the top whenever the hand changes or the answers (re)appear; kept otherwise.
    LaunchedEffect(hand, visible) { scroll.scrollTo(0) }
    when {
        // 隐藏态: blank.
        !visible -> Box(modifier)
        // 无解态: nothing but the two big characters, centered.
        answers.isEmpty() -> Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("无解", fontSize = 36.sp, fontWeight = FontWeight.Bold)
        }
        // 列表态: header plus one row per solution, left aligned, selectable as one text.
        else -> key(hand) {
            SelectionContainer {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = HandPadding, vertical = 12.dp),
                ) {
                    Text(
                        "共 ${answers.size} 种解法",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.padding(top = 4.dp))
                    answers.forEach { solution ->
                        Text(
                            solution,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("answer-row"),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 18.sp,
                        )
                    }
                }
            }
        }
    }
}

// --- 我来出题 panel ---

/**
 * The sheet is composed while it animates in or out. While closing, it shows
 * the input as it was at the moment of the click, although the state has
 * already moved on (promote.md 6.4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputSheet(
    state: UiState,
    tile: Dp,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onClearInput: () -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(state.sheetOpen) { if (state.sheetOpen) shown = true }

    if (shown) {
        // Hidden + Expanded only: the sheet never rests half expanded (promote.md 5.2).
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        var frozenInput by remember { mutableStateOf(state.sheetInput) }
        if (state.sheetOpen) frozenInput = state.sheetInput
        LaunchedEffect(state.sheetOpen) {
            if (!state.sheetOpen) {
                sheetState.hide()
                shown = false
            }
        }
        ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState) {
            SheetContent(frozenInput, tile, onDigit, onBackspace, onClearInput, onSubmit, onClose)
        }
    }
}

@Composable
private fun SheetContent(
    input: List<Int>,
    tile: Dp,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onClearInput: () -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = HandPadding).padding(top = 8.dp, bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("我来出题", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(CloseIcon, contentDescription = "退出") }
        }
        Spacer(Modifier.padding(top = 8.dp))
        val slotSide = tile * 0.8f
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TileGap, Alignment.CenterHorizontally),
        ) {
            for (i in 0 until input.size.coerceAtLeast(4)) {
                Tile(slotSide, highlighted = i == input.size) {
                    AutoSizeText(
                        text = input.getOrNull(i)?.toString() ?: "",
                        modifier = Modifier.testTag("slot-$i"),
                        maxFontSize = tileFontSize(slotSide),
                        style = TextStyle(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.padding(top = 16.dp))
        Keypad(onDigit = onDigit, onBackspace = onBackspace, onClearInput = onClearInput)
        Spacer(Modifier.padding(top = 16.dp))
        Button(
            onClick = onSubmit,
            enabled = input.size == 4,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("出题") }
    }
}

@Composable
private fun Keypad(onDigit: (Int) -> Unit, onBackspace: () -> Unit, onClearInput: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KeypadRows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { n ->
                    Key("key-$n", onClick = { onDigit(n) }) { AutoSizeText("$n", maxFontSize = 20.sp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Key("key-13", onClick = { onDigit(13) }) { AutoSizeText("13", maxFontSize = 20.sp) }
            Key("key-backspace", onClick = onBackspace) {
                Icon(BackspaceIcon, contentDescription = "退格", tint = LocalContentColor.current)
            }
            Key("key-clear", weight = 2f, onClick = onClearInput) { AutoSizeText("清空", maxFontSize = 20.sp) }
        }
    }
}

@Composable
private fun RowScope.Key(tag: String, weight: Float = 1f, onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.weight(weight).heightIn(min = 56.dp).testTag(tag),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Box(Modifier.fillMaxWidth().padding(4.dp), contentAlignment = Alignment.Center) { content() }
    }
}
