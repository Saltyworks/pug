package cx.ring.debug

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetBehavior
import cx.ring.databinding.FragCallBinding

/** Test-only screen that shows the call button bar the way a call does. Not shipped. */
class CallBarPreviewActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = FragCallBinding.inflate(layoutInflater)
        setContentView(b.root)
        val few = intent.getBooleanExtra("few", false)
        b.callCoordinatorOptionContainer.isVisible = true
        b.callOptionsBottomSheet.isVisible = true
        b.holdActionRow.isVisible = false
        b.callOnHoldBanner.isVisible = false
        listOf(b.soundBtnContainer, b.microphoneBtnContainer, b.hngUpBtnContainer, b.videocamBtnContainer,
            b.filtersBtnContainer, b.addParticipantContainer, b.sharescreenBtnContainer,
            b.dialpadBtnContainer, b.raiseHandBtnContainer, b.extensionsBtnContainer).forEach { it.isVisible = true }
        if (few) {
            b.dialpadBtnContainer.isVisible = false
            b.raiseHandBtnContainer.isVisible = false
            b.extensionsBtnContainer.isVisible = false
        }
        val behavior = BottomSheetBehavior.from(b.callOptionsBottomSheet)
        b.root.postDelayed({
            val density = resources.displayMetrics.density
            val inset = ViewCompat.getRootWindowInsets(b.root)
                ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
            b.callDrawerHandle.visibility = View.INVISIBLE
            b.callOptionsBottomSheet.setPadding(0, 0, 0, inset)
            behavior.peekHeight = ((10f * density) + b.callParametersGrid.height + inset).toInt()
            behavior.isHideable = false
            behavior.isDraggable = false
            behavior.state = BottomSheetBehavior.STATE_COLLAPSED
            // Toggle a button mid-call like the camera does.
            b.root.postDelayed({ b.filtersBtnContainer.isVisible = false }, 4000)
            b.root.postDelayed({ b.filtersBtnContainer.isVisible = true }, 6000)
        }, 1000)
    }
}
