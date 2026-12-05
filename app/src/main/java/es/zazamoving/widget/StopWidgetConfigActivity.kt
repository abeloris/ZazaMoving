package es.zazamoving.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import es.zazamoving.appContainer
import es.zazamoving.applyChosenColor
import es.zazamoving.databinding.ActivityWidgetConfigBinding
import es.zazamoving.ui.StopItem
import es.zazamoving.ui.stops.StopAdapter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Se abre al poner el widget (y al reconfigurarlo): lista las paradas y
 * estaciones favoritas; tocar una la asigna al widget y lo pinta.
 */
class StopWidgetConfigActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        applyChosenColor()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Si se sale sin elegir, el sistema no pone el widget.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()

        val binding = ActivityWidgetConfigBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }
        val adapter = StopAdapter(onClick = { item ->
            StopWidget.assign(this, id, item.stop.key)
            lifecycleScope.launch {
                StopWidget.refresh(applicationContext, intArrayOf(id))
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                finish()
            }
        })
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter

        lifecycleScope.launch {
            val container = appContainer
            val favourites = container.preferences.favourites.first()
            val stops = container.stopRepository.stops.first()
                .filter { it.key in favourites }
                .sortedWith(compareBy({ it.mode }, { it.name }))
            adapter.submitList(stops.map { StopItem(it, distanceMeters = null, favourite = true) })
            binding.empty.isVisible = stops.isEmpty()
        }
    }
}
