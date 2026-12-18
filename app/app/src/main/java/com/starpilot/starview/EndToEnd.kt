package com.starpilot.starview

import android.view.View

/**
 * 2.97.0: StarPilot took out the driving-mode choice on Dec 16 ("We'll Always Have WD40": Chill, End to End and the
 * automatic switching between them, Conditional Mode). End to End is always on whenever openpilot drives the pedals
 * (selfdrived: not Safe Mode and openpilot longitudinal), and nothing that drives the car reads ExperimentalMode any
 * more. The tablet's switches for it only flipped that leftover param (owner, Dec 17: the wheel "doesn't do anything",
 * "remove anything related"), so they go:
 *  - tapping the wheel: opens the torque history instead (TorqueHistory.hybWheelTap)
 *  - the voice command "experimental" / "chill": says End to End is always on (MainActivity.runVoice)
 *  - the Quick menu's End to End tile ([quickTiles])
 *  - the parked home screen's EXPERIMENTAL / CHILL MODE button ([hide])
 *  - the old settings list's "Longitudinal control mode" chooser ([modeChooserGone])
 * The drive-mode words elsewhere (DrivingMode, the wheel icon) still read selfdriveState, which says what the comma does.
 */
object EndToEnd {
  const val ALWAYS = "End to End is always on now"

  /** QuickPanel.paint: its tiles without the first one, the End to End tile (9 tiles, a full 3 x 3 grid) */
  @JvmStatic
  fun quickTiles(tiles: Array<View?>): List<View?> = tiles.drop(1)

  /** OffroadHome's End to End button, right after it is made */
  @JvmStatic
  fun hide(v: View?) {
    v?.visibility = View.GONE
  }

  /** CatalogPanel.buildLongitudinalMode: nothing to choose any more */
  @JvmStatic
  fun modeChooserGone(): Boolean = true
}
