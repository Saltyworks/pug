/*
 *  Pug chess: the piece pictures.
 *
 *  This program is free software; you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation; either version 3 of the License, or
 *  (at your option) any later version.
 */
package cx.ring.games.chess

import androidx.annotation.DrawableRes
import cx.ring.R

object ChessPieces {
    @DrawableRes
    fun drawable(p: Char): Int = when (p) {
        'P' -> R.drawable.pug_chess_wp; 'N' -> R.drawable.pug_chess_wn; 'B' -> R.drawable.pug_chess_wb
        'R' -> R.drawable.pug_chess_wr; 'Q' -> R.drawable.pug_chess_wq; 'K' -> R.drawable.pug_chess_wk
        'p' -> R.drawable.pug_chess_bp; 'n' -> R.drawable.pug_chess_bn; 'b' -> R.drawable.pug_chess_bb
        'r' -> R.drawable.pug_chess_br; 'q' -> R.drawable.pug_chess_bq; else -> R.drawable.pug_chess_bk
    }
}
