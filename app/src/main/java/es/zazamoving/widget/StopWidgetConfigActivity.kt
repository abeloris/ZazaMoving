package es.zazamoving.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.lifecycleScope
import es.zazamoving.ZazaMovingApplication
import es.zazamoving.appContainer
import es.zazamoving.core.designsystem.component.EmptyTile
import es.zazamoving.core.designsystem.component.GroupedRow
import es.zazamoving.core.designsystem.component.ScreenTitle
import es.zazamoving.core.designsystem.theme.ZazaMovingTheme
import es.zazamoving.core.stops.StopItem
import es.zazamoving.core.ui.R
import es.zazamoving.core.ui.StopRowContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import es.zazamoving.core.designsystem.R as DR

/**
 * Se abre al poner el widget (y al reconfigurarlo): lista las paradas y
 * estaciones favoritas; tocar una la asigna al widget y lo pinta.
 */
class StopWidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Si se sale sin elegir, el sistema no pone el widget.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()

        val startup = (application as ZazaMovingApplication).startup
        setContent {
            ZazaMovingTheme(color = startup.color, pureBlack = startup.pureBlack) {
                val stops by produceState<List<StopItem>?>(null) {
                    val favourites = appContainer.preferences.favourites.first()
                    value = appContainer.stopRepository.stops.first()
                        .filter { it.key in favourites }
                        .sortedWith(compareBy({ it.mode }, { it.name }))
                        .map { StopItem(it, distanceMeters = null, favourite = true) }
                }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item { ScreenTitle(stringResource(R.string.widget_pick_title)) }
                        val list = stops ?: return@LazyColumn
                        if (list.isEmpty()) {
                            item { EmptyTile(stringResource(R.string.widget_pick_empty), icon = painterResource(DR.drawable.ic_star_border)) }
                        }
                        itemsIndexed(list, key = { _, item -> item.stop.key.encode() }) { index, item ->
                            GroupedRow(index, list.size, onClick = { pick(id, item) }) { StopRowContent(item) }
                        }
                    }
                }
            }
        }
    }

    private fun pick(id: Int, item: StopItem) {
        StopWidget.assign(this, id, item.stop.key)
        lifecycleScope.launch {
            StopWidget.refresh(applicationContext, intArrayOf(id))
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            finish()
        }
    }
}
