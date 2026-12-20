/*
 *  Pug filters: the face effect stickers, drawn in code.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.filters

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

/**
 * Each sticker is drawn in a 400 x 560 frame in which the eyes are 100 apart and
 * the point between them is at (200, 340). [PugFilters.stickerRect] puts the
 * frame over a face.
 */
object PugStickers {
    private const val W = 400f
    private const val H = 560f
    private const val CX = 200f
    private const val CY = 340f

    fun draw(effect: PugFilters.Effect, scale: Float): Bitmap {
        val bmp = Bitmap.createBitmap((W * scale).toInt(), (H * scale).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        c.translate(CX, CY) // from here on (0, 0) is between the eyes
        when (effect) {
            PugFilters.Effect.NONE -> {}
            PugFilters.Effect.PUG -> pug(c)
            PugFilters.Effect.KITTY -> kitty(c)
            PugFilters.Effect.BUNNY -> bunny(c)
            PugFilters.Effect.SHADES -> shades(c)
            PugFilters.Effect.CROWN -> crown(c)
            PugFilters.Effect.PARTY -> party(c)
            PugFilters.Effect.MOUSTACHE -> moustache(c)
            PugFilters.Effect.HEARTS -> hearts(c)
            PugFilters.Effect.MASK -> mask(c)
        }
        return bmp
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = width
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private fun mirrored(c: Canvas, block: (Float) -> Unit) {
        block(1f)
        c.save(); c.scale(-1f, 1f); block(-1f); c.restore()
    }

    private fun pug(c: Canvas) {
        // Folded black velvet ears on top of the head.
        mirrored(c) { _ ->
            val ear = Path().apply {
                moveTo(55f, -150f)
                cubicTo(95f, -205f, 165f, -200f, 175f, -150f)
                cubicTo(182f, -110f, 165f, -70f, 140f, -55f)
                cubicTo(128f, -85f, 105f, -118f, 55f, -150f)
                close()
            }
            c.drawPath(ear, fill(Color.BLACK).apply {
                shader = LinearGradient(60f, -200f, 170f, -60f, 0xFF3A322D.toInt(), 0xFF0E0B0A.toInt(), Shader.TileMode.CLAMP)
            })
            val fold = Path().apply {
                moveTo(80f, -160f); cubicTo(115f, -178f, 150f, -168f, 160f, -140f)
            }
            c.drawPath(fold, stroke(0x66FFFFFF, 4f))
        }
        // Dark muzzle.
        c.drawOval(RectF(-85f, 30f, 85f, 150f), fill(Color.BLACK).apply {
            shader = RadialGradient(0f, 85f, 95f, intArrayOf(0xCC120E0C.toInt(), 0x99120E0C.toInt(), 0x00120E0C), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        })
        // Wrinkle over the nose.
        c.drawPath(Path().apply { moveTo(-45f, 38f); quadTo(0f, 20f, 45f, 38f) }, stroke(0xAA1A1412.toInt(), 6f))
        // Nose.
        val nose = Path().apply {
            moveTo(0f, 52f)
            cubicTo(28f, 50f, 42f, 58f, 40f, 72f)
            cubicTo(38f, 90f, 18f, 98f, 0f, 98f)
            cubicTo(-18f, 98f, -38f, 90f, -40f, 72f)
            cubicTo(-42f, 58f, -28f, 50f, 0f, 52f)
            close()
        }
        c.drawPath(nose, fill(Color.BLACK).apply {
            shader = RadialGradient(-10f, 62f, 50f, 0xFF3B3532.toInt(), 0xFF050404.toInt(), Shader.TileMode.CLAMP)
        })
        mirrored(c) { _ -> c.drawOval(RectF(10f, 74f, 26f, 86f), fill(0xFF000000.toInt())) }
        c.drawOval(RectF(-22f, 58f, -4f, 66f), fill(0x88FFFFFF.toInt()))
        c.drawLine(0f, 98f, 0f, 116f, stroke(0xFF0E0B0A.toInt(), 5f))
        c.drawPath(Path().apply { moveTo(-34f, 122f); quadTo(-16f, 132f, 0f, 116f); quadTo(16f, 132f, 34f, 122f) },
            stroke(0xFF0E0B0A.toInt(), 5f))
    }

    private fun kitty(c: Canvas) {
        mirrored(c) { _ ->
            val ear = Path().apply { moveTo(40f, -150f); lineTo(105f, -255f); lineTo(150f, -120f); close() }
            c.drawPath(ear, fill(0xFFF0A04B.toInt()))
            c.drawPath(ear, stroke(0xFF7A4518.toInt(), 6f))
            val inner = Path().apply { moveTo(65f, -150f); lineTo(105f, -222f); lineTo(132f, -135f); close() }
            c.drawPath(inner, fill(0xFFF7B6C2.toInt()))
            for (i in 0..2) {
                val y = 92f + i * 18f
                c.drawLine(48f, y - 6f, 170f, y - 22f + i * 22f, stroke(0x66000000, 7f))
                c.drawLine(48f, y - 6f, 170f, y - 22f + i * 22f, stroke(Color.WHITE, 3.5f))
            }
        }
        val nose = Path().apply { moveTo(-20f, 68f); lineTo(20f, 68f); lineTo(0f, 90f); close() }
        c.drawPath(nose, fill(0xFFF08AA0.toInt()))
        c.drawPath(nose, stroke(0xFF8A3A4B.toInt(), 4f))
    }

    private fun bunny(c: Canvas) {
        mirrored(c) { _ ->
            c.save()
            c.rotate(12f, 60f, -160f)
            c.drawOval(RectF(25f, -295f, 95f, -130f), fill(Color.WHITE))
            c.drawOval(RectF(25f, -295f, 95f, -130f), stroke(0xFFC9C2BD.toInt(), 5f))
            c.drawOval(RectF(42f, -275f, 78f, -150f), fill(0xFFF7B6C2.toInt()))
            c.restore()
        }
        c.drawOval(RectF(-16f, 66f, 16f, 88f), fill(0xFFF08AA0.toInt()))
        c.drawOval(RectF(-7f, 69f, 3f, 75f), fill(0x99FFFFFF.toInt()))
        mirrored(c) { _ -> c.drawCircle(78f, 78f, 26f, fill(0x55FF7A9A)) }
    }

    private fun shades(c: Canvas) {
        val frame = fill(0xFF141414.toInt())
        mirrored(c) { _ ->
            val lens = RectF(8f, -32f, 100f, 36f)
            c.drawRoundRect(RectF(lens).apply { inset(-7f, -7f) }, 30f, 30f, frame)
            c.drawRoundRect(lens, 26f, 26f, fill(Color.BLACK).apply {
                shader = LinearGradient(0f, -32f, 0f, 36f, 0xF0303A48.toInt(), 0xF0070809.toInt(), Shader.TileMode.CLAMP)
            })
            c.drawPath(Path().apply { moveTo(28f, -20f); lineTo(52f, -20f); lineTo(34f, 18f); lineTo(20f, 18f); close() }, fill(0x33FFFFFF))
            c.drawLine(107f, -18f, 140f, -10f, stroke(0xFF141414.toInt(), 10f))
        }
        c.drawPath(Path().apply { moveTo(-14f, -14f); quadTo(0f, -26f, 14f, -14f) }, stroke(0xFF141414.toInt(), 10f))
    }

    private fun crown(c: Canvas) {
        val body = Path().apply {
            moveTo(-110f, -150f)
            lineTo(-125f, -255f); lineTo(-62f, -200f); lineTo(0f, -275f); lineTo(62f, -200f); lineTo(125f, -255f)
            lineTo(110f, -150f); close()
        }
        c.drawPath(body, fill(Color.BLACK).apply {
            shader = LinearGradient(0f, -275f, 0f, -150f, 0xFFFFE07A.toInt(), 0xFFD18A12.toInt(), Shader.TileMode.CLAMP)
        })
        c.drawPath(body, stroke(0xFF8A5A08.toInt(), 5f))
        c.drawRoundRect(RectF(-115f, -170f, 115f, -140f), 8f, 8f, fill(0xFFE9A92A.toInt()))
        c.drawRoundRect(RectF(-115f, -170f, 115f, -140f), 8f, 8f, stroke(0xFF8A5A08.toInt(), 5f))
        val gems = listOf(-70f to 0xFF2F7DE1.toInt(), 0f to 0xFFE0314B.toInt(), 70f to 0xFF2BB673.toInt())
        for ((x, color) in gems) {
            c.drawCircle(x, -155f, 10f, fill(color))
            c.drawCircle(x - 3f, -158f, 3.5f, fill(0xAAFFFFFF.toInt()))
        }
        for (x in listOf(-125f, 0f, 125f)) c.drawCircle(x, if (x == 0f) -278f else -258f, 10f, fill(0xFFFFE9A0.toInt()))
    }

    private fun party(c: Canvas) {
        c.save()
        c.rotate(-10f, 0f, -150f)
        val cone = Path().apply { moveTo(-75f, -150f); lineTo(0f, -305f); lineTo(75f, -150f); close() }
        c.drawPath(cone, fill(0xFFF5A94D.toInt()))
        c.save()
        c.clipPath(cone)
        val stripe = fill(0xFFE5497A.toInt())
        for (i in 0..5) {
            val y = -310f + i * 34f
            c.drawPath(Path().apply { moveTo(-90f, y + 30f); lineTo(90f, y - 6f); lineTo(90f, y + 8f); lineTo(-90f, y + 44f); close() }, stripe)
        }
        for (i in 0..6) c.drawCircle(-40f + (i * 37 % 80), -175f - i * 20f, 5f, fill(0xFFFFF3C4.toInt()))
        c.restore()
        c.drawPath(cone, stroke(0xFF8C4A12.toInt(), 4f))
        c.drawCircle(0f, -308f, 18f, fill(0xFFFFF3C4.toInt()))
        c.drawCircle(0f, -308f, 18f, stroke(0xFFE5497A.toInt(), 4f))
        c.restore()
    }

    private fun moustache(c: Canvas) {
        c.translate(0f, -8f) // just under the nose
        val m = Path().apply {
            moveTo(0f, 100f)
            cubicTo(20f, 86f, 60f, 88f, 82f, 112f)
            cubicTo(96f, 126f, 120f, 124f, 128f, 104f)
            cubicTo(130f, 132f, 104f, 150f, 74f, 138f)
            cubicTo(46f, 128f, 22f, 124f, 0f, 128f)
            cubicTo(-22f, 124f, -46f, 128f, -74f, 138f)
            cubicTo(-104f, 150f, -130f, 132f, -128f, 104f)
            cubicTo(-120f, 124f, -96f, 126f, -82f, 112f)
            cubicTo(-60f, 88f, -20f, 86f, 0f, 100f)
            close()
        }
        c.drawPath(m, fill(Color.BLACK).apply {
            shader = LinearGradient(0f, 88f, 0f, 145f, 0xFF4A2F1E.toInt(), 0xFF1C110A.toInt(), Shader.TileMode.CLAMP)
        })
        c.drawPath(Path().apply { moveTo(-60f, 108f); quadTo(-30f, 100f, -8f, 110f); moveTo(60f, 108f); quadTo(30f, 100f, 8f, 110f) },
            stroke(0x40FFFFFF, 3f))
    }

    private fun heart(c: Canvas, x: Float, y: Float, size: Float, paint: Paint) {
        val s = size / 2f
        val p = Path().apply {
            moveTo(x, y + s * 0.95f)
            cubicTo(x - s * 1.4f, y - s * 0.1f, x - s * 0.75f, y - s * 1.15f, x, y - s * 0.45f)
            cubicTo(x + s * 0.75f, y - s * 1.15f, x + s * 1.4f, y - s * 0.1f, x, y + s * 0.95f)
            close()
        }
        c.drawPath(p, paint)
    }

    private fun hearts(c: Canvas) {
        mirrored(c) { _ ->
            heart(c, 50f, 2f, 80f, fill(Color.BLACK).apply {
                shader = RadialGradient(38f, -12f, 60f, 0xFFFF6B86.toInt(), 0xFFD11A3F.toInt(), Shader.TileMode.CLAMP)
            })
            heart(c, 50f, 2f, 80f, stroke(0xFF7E0B22.toInt(), 4f))
            c.drawOval(RectF(28f, -18f, 42f, -8f), fill(0x99FFFFFF.toInt()))
            c.drawCircle(88f, 80f, 26f, fill(0x55FF6B86))
            heart(c, 130f, -110f, 34f, fill(0xFFFF6B86.toInt()))
        }
        heart(c, 0f, -175f, 40f, fill(0xFFD11A3F.toInt()))
    }

    private fun mask(c: Canvas) {
        val m = Path().apply {
            moveTo(0f, -18f)
            cubicTo(30f, -42f, 90f, -48f, 122f, -26f)
            cubicTo(140f, -12f, 136f, 22f, 112f, 34f)
            cubicTo(80f, 50f, 34f, 40f, 0f, 22f)
            cubicTo(-34f, 40f, -80f, 50f, -112f, 34f)
            cubicTo(-136f, 22f, -140f, -12f, -122f, -26f)
            cubicTo(-90f, -48f, -30f, -42f, 0f, -18f)
            close()
            addOval(RectF(24f, -18f, 78f, 18f), Path.Direction.CCW)
            addOval(RectF(-78f, -18f, -24f, 18f), Path.Direction.CCW)
            fillType = Path.FillType.EVEN_ODD
        }
        c.drawPath(m, fill(Color.BLACK).apply {
            shader = LinearGradient(0f, -48f, 0f, 48f, 0xFF2B2A33.toInt(), 0xFF0B0A0F.toInt(), Shader.TileMode.CLAMP)
        })
        c.drawPath(m, stroke(0xFFF5A94D.toInt(), 3f))
        mirrored(c) { _ -> c.drawLine(128f, -10f, 175f, -40f, stroke(0xFF0B0A0F.toInt(), 8f)) }
    }
}
