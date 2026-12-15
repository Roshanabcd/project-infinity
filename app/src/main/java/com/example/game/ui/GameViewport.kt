package com.example.game.ui

import android.opengl.GLSurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.game.core.GameManager
import com.example.game.engine.InfinityRenderer

/**
 * Native Android OpenGL ES 3.0 viewport hosting InfinityRenderer inside GLSurfaceView.
 * Strictly separated from the Compose HUD/Menu overlay layer.
 */
@Composable
fun GameViewport(
    gameManager: GameManager,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val renderer = remember(gameManager) { InfinityRenderer(gameManager) }

    val glSurfaceView = remember(context, renderer) {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            setEGLConfigChooser(8, 8, 8, 8, 24, 0)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }

    DisposableEffect(lifecycleOwner, glSurfaceView, renderer) {
        var disposed = false
        val observer = LifecycleEventObserver { _, event ->
            if (disposed) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> runCatching { glSurfaceView.onResume() }
                Lifecycle.Event.ON_PAUSE -> runCatching { glSurfaceView.onPause() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            disposed = true
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { glSurfaceView.queueEvent { renderer.releaseGpuResources() } }
            runCatching { glSurfaceView.onPause() }
        }
    }

    AndroidView(
        factory = { glSurfaceView },
        modifier = modifier.testTag("gl_3d_viewport")
    )
}
