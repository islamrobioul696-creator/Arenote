package com.arenote.app

import android.graphics.*
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun App.writeImage(name: String, bitmap: Bitmap) {
    val temp = file("$name.tmp")
    try {
        temp.outputStream().use {
            val format = if (name.endsWith(".png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val quality = if (name.endsWith(".png")) 100 else 85
            check(bitmap.compress(format, quality, it))
        }
        check(temp.renameTo(file(name)))
    } finally {
        temp.delete() // no-op after a successful rename
    }
}

/** Copies a picked image into private storage, safely scaled down to save space & memory. */
fun App.importImage(uri: Uri, name: String) {
    val bitmap = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / 1600))
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1600)
        contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })!!
        }
    }
    writeImage(name, bitmap)
}

@Composable fun Media(name: String, version: Long, editable: Boolean, changed: () -> Unit = {}) {
    val app = LocalContext.current.applicationContext as App
    val drawing = name.endsWith(".png")
    val state by produceState<Any?>(null, name, if (editable) 0L else version) {
        value = withContext(app.disk) {
            runCatching {
                BitmapFactory.decodeFile(app.file(name).path, BitmapFactory.Options().apply {
                    inMutable = true; inSampleSize = if (editable) 1 else 2
                }) ?: if (drawing && !app.file(name).exists()) {
                    Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                } else null
            }.getOrNull() ?: false
        }
    }
    val b = state as? Bitmap ?: run {
        Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
            if (state == null) CircularProgressIndicator() else Text("Image unavailable")
        }
        return
    }
    val ratio = Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height)
    var tick by remember { mutableIntStateOf(0) }
    val pen = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; strokeWidth = 8f; strokeCap = Paint.Cap.ROUND
        }
    }
    val touch = if (editable && drawing) Modifier.pointerInput(b) {
        detectDragGestures(onDragEnd = {
            val copy = b.copy(Bitmap.Config.ARGB_8888, false)
            app.scope.launch(app.disk) { runCatching { app.writeImage(name, copy) } }
            changed()
        }) { change, drag ->
            change.consume()
            val s = b.width.toFloat() / size.width
            val to = change.position
            val from = to - drag
            android.graphics.Canvas(b).drawLine(from.x * s, from.y * s, to.x * s, to.y * s, pen)
            tick++
        }
    } else Modifier
    Canvas(ratio.then(touch)) {
        tick // redraw while drawing
        drawIntoCanvas { it.nativeCanvas.drawBitmap(b, null, RectF(0f, 0f, size.width, size.height), null) }
    }
}
