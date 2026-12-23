package app.cams.client.ui

import kotlinx.coroutines.launch
import app.cams.client.domain.awayInput
import app.cams.client.domain.AwayInput
import app.cams.client.domain.ServerConfig
import app.cams.client.data.FrigateProber
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.AlertDialog
import app.cams.client.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.cams.client.BuildConfig
import app.cams.client.data.Connection
import app.cams.client.data.LayoutData
import app.cams.client.data.LayoutOverride
import app.cams.client.domain.LiveBlock
import app.cams.client.domain.LiveLayout
import kotlin.math.roundToInt

internal val LANDSCAPE_H = 72.dp
internal val TILE_GAP = 8.dp
internal val SWIPE_ROW_H = 52.dp

/** A portrait tile is as tall as the stack of landscape tiles it stands beside in Live. */
private fun tileHeight(shape: Float): Dp {
    if (shape >= 1f) return LANDSCAPE_H
    val n = LiveLayout.stackSize(shape)
    return LANDSCAPE_H * n + TILE_GAP * (n - 1)
}

internal data class DragInfo(
    val camera: String,
    val isPortrait: Boolean,
    val position: Offset,
    val size: Size,
    val cancelled: Boolean = false,
)

@Composable
private fun LiveLayoutCard(
    cameras: List<String>,
    connection: Connection,
    onDragStart: (DragInfo) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
) {
    var draftLeft by remember { mutableStateOf(emptyList<String>()) }
    var draftRight by remember { mutableStateOf(emptyList<String>()) }
    var draggingCamera by remember { mutableStateOf<String?>(null) }
    // Plain HashMap — bounds change every frame, no need to trigger recomposition
    val itemBounds = remember { HashMap<String, Rect>() }
    val columnBounds = remember { HashMap<String, Rect>() }

    // Derive initial columns: match what LiveLayout.blocks() would display
    LaunchedEffect(cameras) {
        val data = LayoutOverride.layout.value
        if (data != null) {
            val set = cameras.toSet()
            val known = data.left.toSet() + data.right.toSet()
            val new = cameras.filter { it !in known }
            draftLeft = data.left.filter { it in set } + new
            draftRight = data.right.filter { it in set }
        } else {
            val (left, right) = automaticColumns(cameras, connection)
            draftLeft = left
            draftRight = right
        }
    }

    fun applyDrop(info: DragInfo) {
        if (info.cancelled) return
        val center = info.position + Offset(info.size.width / 2, info.size.height / 2)
        val leftCol = columnBounds[COLUMN_LEFT]
        val rightCol = columnBounds[COLUMN_RIGHT]
        val goLeft = if (leftCol == null || rightCol == null) true else center.x < (leftCol.right + rightCol.left) / 2

        val mLeft = draftLeft.toMutableList().also { it.remove(info.camera) }
        val mRight = draftRight.toMutableList().also { it.remove(info.camera) }
        val target = if (goLeft) mLeft else mRight
        val index = target.indexOfFirst { center.y < (itemBounds[it]?.center?.y ?: Float.MAX_VALUE) }
        target.add(if (index < 0) target.size else index, info.camera)

        draftLeft = mLeft
        draftRight = mRight
        LayoutOverride.save(LayoutData(mLeft, mRight))
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.live_layout), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.live_layout_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val colWidthDp = (maxWidth - 12.dp) / 2

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CameraColumn(
                        key = COLUMN_LEFT,
                        label = stringResource(R.string.column_left),
                        cameras = draftLeft,
                        draggingCamera = draggingCamera,
                        shape = connection::cameraShape,
                        itemBounds = itemBounds,
                        columnBounds = columnBounds,
                        onDragStart = { info -> draggingCamera = info.camera; onDragStart(info) },
                        onDrag = onDrag,
                        onDragEnd = { info -> applyDrop(info); draggingCamera = null; onDragEnd() },
                        modifier = Modifier.width(colWidthDp),
                    )
                    CameraColumn(
                        key = COLUMN_RIGHT,
                        label = stringResource(R.string.column_right),
                        cameras = draftRight,
                        draggingCamera = draggingCamera,
                        shape = connection::cameraShape,
                        itemBounds = itemBounds,
                        columnBounds = columnBounds,
                        onDragStart = { info -> draggingCamera = info.camera; onDragStart(info) },
                        onDrag = onDrag,
                        onDragEnd = { info -> applyDrop(info); draggingCamera = null; onDragEnd() },
                        modifier = Modifier.width(colWidthDp),
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    LayoutOverride.clearLayout()
                    val (left, right) = automaticColumns(cameras, connection)
                    draftLeft = left
                    draftRight = right
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.reset_layout))
            }
        }
    }
}

/** The two columns of the automatic Live grid: each camera on the side where Live shows it. */
private fun automaticColumns(cameras: List<String>, connection: Connection): Pair<List<String>, List<String>> {
    val left = mutableListOf<String>()
    val right = mutableListOf<String>()
    LiveLayout.blocks(cameras.map { connection.cameraShape(it) }).forEach { block ->
        when (block) {
            is LiveBlock.WithTall -> {
                block.stack.forEach { left += cameras[it] }
                right += cameras[block.tall]
            }
            is LiveBlock.Row -> block.cameras.forEachIndexed { idx, i ->
                if (idx % 2 == 0) left += cameras[i] else right += cameras[i]
            }
        }
    }
    return left to right
}

@Composable
private fun CameraColumn(
    key: String,
    label: String,
    cameras: List<String>,
    draggingCamera: String?,
    shape: (String) -> Float,
    itemBounds: HashMap<String, Rect>,
    columnBounds: HashMap<String, Rect>,
    onDragStart: (DragInfo) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: (DragInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)

    Column(
        modifier.onGloballyPositioned { columnBounds[key] = it.boundsInWindow() },
        verticalArrangement = Arrangement.spacedBy(TILE_GAP),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp),
        )
        cameras.forEach { camera ->
            key(camera) {
                val aspect = shape(camera)
                val portrait = aspect < 1f
                val h = tileHeight(aspect)
                val isDragging = draggingCamera == camera

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(h)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isDragging) MaterialTheme.colorScheme.outlineVariant
                            else MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                        .onGloballyPositioned { coords -> itemBounds[camera] = coords.boundsInWindow() }
                ) {
                    // Content stays composed while dragging (only hidden): removing it would cancel the gesture.
                    Box(Modifier.fillMaxSize().alpha(if (isDragging) 0f else 1f)) {
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
                        Row(
                            Modifier.align(Alignment.BottomStart).padding(8.dp)
                                .clip(CircleShape).background(Color.Black.copy(alpha = 0.6f))
                                .padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(camera, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                        if (portrait) {
                            Text(
                                stringResource(R.string.portrait),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xFF1E3358))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(48.dp)
                                .pointerInput(camera) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        val bounds = itemBounds[camera] ?: return@awaitEachGesture
                                        var info = DragInfo(
                                            camera = camera,
                                            isPortrait = portrait,
                                            position = bounds.topLeft,
                                            size = bounds.size,
                                        )
                                        currentOnDragStart(info)
                                        var finished = false
                                        try {
                                            drag(down.id) { change ->
                                                val delta = change.positionChange()
                                                change.consume()
                                                info = info.copy(position = info.position + delta)
                                                currentOnDrag(delta)
                                            }
                                            finished = true
                                        } finally {
                                            if (finished) currentOnDragEnd(info) else currentOnDragEnd(info.copy(cancelled = true))
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.DragHandle, contentDescription = stringResource(R.string.move_camera, camera), tint = Color.White.copy(alpha = 0.8f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DragShadow(camera: String, isPortrait: Boolean, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .width(width)
            .height(height)
            .shadow(8.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
        Row(
            Modifier.align(Alignment.BottomStart).padding(8.dp)
                .clip(CircleShape).background(Color.Black.copy(alpha = 0.6f))
                .padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
        ) {
            Text(camera, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
        if (isPortrait) {
            Text(
                stringResource(R.string.portrait),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF1E3358))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

/** Keys of the two layout columns (not shown; the labels are translated). */
private const val COLUMN_LEFT = "left"
private const val COLUMN_RIGHT = "right"

/**
 * The Live layout editor with its floating drag shadow: used in Settings and in the "Arrange your cameras" step.
 * The shadow is drawn in this box, above the card, while a camera is dragged.
 */
@Composable
fun CameraArranger(cameras: List<String>, connection: Connection, modifier: Modifier = Modifier) {
    var dragInfo by remember { mutableStateOf<DragInfo?>(null) }
    var boxTopLeft by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.onGloballyPositioned { boxTopLeft = it.positionInWindow() }) {
        LiveLayoutCard(
            cameras = cameras,
            connection = connection,
            onDragStart = { info -> dragInfo = info },
            onDrag = { delta -> dragInfo = dragInfo?.copy(position = dragInfo!!.position + delta) },
            onDragEnd = { dragInfo = null },
        )
        dragInfo?.let { info ->
            val density = LocalDensity.current
            val rel = info.position - boxTopLeft
            DragShadow(
                camera = info.camera,
                isPortrait = info.isPortrait,
                width = with(density) { info.size.width.toDp() },
                height = with(density) { info.size.height.toDp() },
                modifier = Modifier.offset { IntOffset(rel.x.roundToInt(), rel.y.roundToInt()) }.zIndex(10f),
            )
        }
    }
}
