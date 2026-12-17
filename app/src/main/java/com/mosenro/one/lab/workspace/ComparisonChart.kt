package com.mosenro.one.lab.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator

@Composable
internal fun ComparisonChart(tag: String, store: WorkspaceStore) {
    val navigator = LocalSpatialNavigator.current
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val item = store.state.comparisons.firstOrNull { it.tag == tag } ?: return
    var width by remember { mutableIntStateOf(0) }
    val compact = store.state.density.compact(with(density) { width.toDp().value })

    DisposableEffect(owner, tag) {
        store.mountComparison(tag)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_DESTROY && !store.arranging && !ownerIsReconfiguring(context)) {
                store.closeComparison(tag)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            store.unmountComparison(tag)
        }
    }

    Column(
        Modifier.fillMaxSize().onSizeChanged { width = it.width }.background(Color(0xFF14211D))
            .verticalScroll(rememberScrollState()).padding(if (compact) 10.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp),
    ) {
        Text("对照图 ${item.number}", color = Color.White, style = PicoTheme.typography.titleMedium)
        Text("${item.research.subject.label} · ${item.research.period.label}", color = Color.White)
        ChartPanel(item.research, compact)
        SubjectPicker(item.research) { store.comparison(tag, it) }
        Text("密度 · ${if (compact) "紧凑" else "舒展"}", color = Color.White)
        SmallButton("关闭对照图 ${item.number}", !store.arranging) {
            store.closeComparison(tag)
            navigator.closeWindowContainer(Panel.B.id, tag)
        }
    }
}
