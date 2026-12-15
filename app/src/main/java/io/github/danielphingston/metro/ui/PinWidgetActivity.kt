package io.github.danielphingston.metro.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.UserManager
import android.util.SizeF
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.danielphingston.metro.MetroApplication
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.data.TileContent
import io.github.danielphingston.metro.ui.components.MetroButton
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroTheme
import io.github.danielphingston.metro.ui.theme.MetroType
import io.github.danielphingston.metro.ui.tiles.PinWidgetFlow
import io.github.danielphingston.metro.ui.tiles.WidgetTiles

/**
 * Handles an app asking to pin one of its widgets to the start screen, as the Claude app does from
 * its own widget chooser. The widget is bound before the request is accepted: see [PinWidgetFlow].
 */
class PinWidgetActivity : ComponentActivity() {
    private var flow: PinWidgetFlow? = null

    /** Start's tiles per row when add was tapped, for sizing the new tile. */
    private var columns = 0

    /** The system's "allow Metro to create widgets" dialog, when Metro may not bind this provider yet. */
    private val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        flow?.onBindResult(it.resultCode == Activity.RESULT_OK)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        flow?.pendingId?.let {
            outState.putInt(KEY_PENDING_ID, it)
            outState.putInt(KEY_COLUMNS, columns)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Closed for good while the bind dialog was up: its answer will never come.
        if (isFinishing) flow?.abandon()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = try {
            getSystemService(LauncherApps::class.java).getPinItemRequest(intent)
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
        val info = request?.takeIf { it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET && it.isValid }
            ?.getAppWidgetProviderInfo(this)
        if (request == null || info == null) {
            finish()
            return
        }
        val metro = application as MetroApplication
        val label = info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
            .ifEmpty { info.provider.packageName }

        val size = WidgetTiles.dimsOf(this, info).let { SizeF(it.minWidth, it.minHeight) }
        // Ids and options as the platform's own launcher passes them: the size options go with the
        // bind, and with the accepted request too, where they reach the app with the new id.
        fun options(id: Int?) = WidgetTiles.sizeOptions(size).apply { if (id != null) putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }
        flow = PinWidgetFlow(object : PinWidgetFlow.System {
            override fun allocate(): Int? = try {
                WidgetTiles.host(this@PinWidgetActivity).allocateAppWidgetId()
            } catch (_: RuntimeException) {
                null // The widget service is gone (rethrown as a RuntimeException).
            }

            override fun bindIfAllowed(id: Int): Boolean = try {
                AppWidgetManager.getInstance(this@PinWidgetActivity).bindAppWidgetIdIfAllowed(id, info.profile, info.provider, options(null))
            } catch (_: RuntimeException) {
                false
            }

            override fun askToBind(id: Int): Boolean = runCatching {
                bind.launch(
                    Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile),
                )
            }.isSuccess

            override fun isBound(id: Int): Boolean = WidgetTiles.providerInfo(this@PinWidgetActivity, id) != null

            override fun accept(id: Int): Boolean = try {
                request.isValid && request.accept(options(id))
            } catch (_: RuntimeException) {
                false
            }

            override fun addTile(id: Int) {
                val cell = WidgetTiles.cellDp(resources.configuration.screenWidthDp, resources.configuration.smallestScreenWidthDp, columns)
                val serial = getSystemService(UserManager::class.java).getSerialNumberForUser(info.profile)
                val span = WidgetTiles.suggestedSpan(WidgetTiles.dimsOf(this@PinWidgetActivity, info), cell, columns)
                metro.tiles.add(
                    TileContent.Widget(id, info.provider.flattenToString(), serial),
                    WidgetTiles.nearestSize(span),
                    span,
                )
            }

            override fun release(id: Int) = WidgetTiles.release(this@PinWidgetActivity, id)

            override fun finish(added: Boolean) {
                if (added) setResult(Activity.RESULT_OK)
                this@PinWidgetActivity.finish()
            }
        })
        savedInstanceState?.getInt(KEY_PENDING_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?.takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
            ?.let {
                columns = savedInstanceState.getInt(KEY_COLUMNS)
                flow?.restore(it)
            }

        fun add(columnsNow: Int) {
            columns = columnsNow
            flow?.add()
        }

        setContent {
            val settings by metro.settings.settings.collectAsStateWithLifecycle(LauncherSettings())
            MetroTheme(settings) {
                Box(
                    Modifier.fillMaxSize().clickable(onClickLabel = "cancel") { finish() },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(Metro.colors.chrome)
                            // Keeps taps on the dialog itself from cancelling it.
                            .clickable(enabled = false, onClick = {})
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetroText("add to start?", MetroType.sectionTitle)
                        MetroText(label, MetroType.body, color = Metro.colors.subtle, maxLines = 2)
                        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MetroButton("add", onClick = { add(WidgetTiles.columnsFor(settings.columns, resources.configuration.smallestScreenWidthDp, resources.configuration.screenWidthDp)) }, modifier = Modifier.weight(1f))
                            MetroButton("cancel", onClick = { finish() }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val KEY_PENDING_ID = "pending_widget_id"
        const val KEY_COLUMNS = "columns"
    }
}
