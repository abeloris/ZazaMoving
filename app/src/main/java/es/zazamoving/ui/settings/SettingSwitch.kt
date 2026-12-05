package es.zazamoving.ui.settings

import android.content.Context
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.withStyledAttributes
import com.google.android.material.materialswitch.MaterialSwitch
import es.zazamoving.R
import es.zazamoving.ui.common.dp

/**
 * Una fila de ajustes: título, explicación corta e interruptor. Tocar en
 * cualquier sitio de la fila cambia el interruptor (no sólo en el botón).
 */
class SettingSwitch(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {

    val toggle: MaterialSwitch

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(72f)
        setPaddingRelative(context.dp(20f), 0, context.dp(16f), 0)
        LayoutInflater.from(context).inflate(R.layout.view_setting_switch, this, true)
        toggle = findViewById(R.id.setting_toggle)
        context.withStyledAttributes(attrs, R.styleable.SettingSwitch) {
            findViewById<TextView>(R.id.setting_title).text = getString(R.styleable.SettingSwitch_settingTitle)
            findViewById<TextView>(R.id.setting_summary).text = getString(R.styleable.SettingSwitch_settingSummary)
        }
        // Toda la fila responde al toque, con su onda, y se lee como un solo interruptor.
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
        setBackgroundResource(ripple.resourceId)
        setOnClickListener { toggle.toggle() }
        toggle.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Switch::class.java.name
                info.isCheckable = true
                if (Build.VERSION.SDK_INT >= 36) {
                    info.setChecked(if (toggle.isChecked) AccessibilityNodeInfo.CHECKED_STATE_TRUE else AccessibilityNodeInfo.CHECKED_STATE_FALSE)
                } else {
                    @Suppress("DEPRECATION")
                    info.isChecked = toggle.isChecked
                }
            }
        }
    }
}
