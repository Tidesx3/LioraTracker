package app.liora.core.designsystem.icon

import app.liora.core.designsystem.resources.Res
import app.liora.core.designsystem.resources.ic_add
import app.liora.core.designsystem.resources.ic_arrow_back
import app.liora.core.designsystem.resources.ic_arrow_drop_down
import app.liora.core.designsystem.resources.ic_arrow_forward
import app.liora.core.designsystem.resources.ic_backspace
import app.liora.core.designsystem.resources.ic_calendar_month
import app.liora.core.designsystem.resources.ic_check
import app.liora.core.designsystem.resources.ic_chevron_left
import app.liora.core.designsystem.resources.ic_chevron_right
import app.liora.core.designsystem.resources.ic_close
import app.liora.core.designsystem.resources.ic_cloud
import app.liora.core.designsystem.resources.ic_compare
import app.liora.core.designsystem.resources.ic_delete
import app.liora.core.designsystem.resources.ic_dns
import app.liora.core.designsystem.resources.ic_download
import app.liora.core.designsystem.resources.ic_drag_indicator
import app.liora.core.designsystem.resources.ic_edit
import app.liora.core.designsystem.resources.ic_exercise
import app.liora.core.designsystem.resources.ic_fitness_center
import app.liora.core.designsystem.resources.ic_folder
import app.liora.core.designsystem.resources.ic_history
import app.liora.core.designsystem.resources.ic_keep
import app.liora.core.designsystem.resources.ic_keyboard_arrow_down
import app.liora.core.designsystem.resources.ic_keyboard_arrow_up
import app.liora.core.designsystem.resources.ic_keyboard_hide
import app.liora.core.designsystem.resources.ic_link
import app.liora.core.designsystem.resources.ic_menu_book
import app.liora.core.designsystem.resources.ic_monitor_weight
import app.liora.core.designsystem.resources.ic_monitoring
import app.liora.core.designsystem.resources.ic_more_vert
import app.liora.core.designsystem.resources.ic_photo_camera
import app.liora.core.designsystem.resources.ic_photo_library
import app.liora.core.designsystem.resources.ic_play_arrow
import app.liora.core.designsystem.resources.ic_qr_code_scanner
import app.liora.core.designsystem.resources.ic_remove
import app.liora.core.designsystem.resources.ic_reorder
import app.liora.core.designsystem.resources.ic_replay
import app.liora.core.designsystem.resources.ic_search
import app.liora.core.designsystem.resources.ic_settings
import app.liora.core.designsystem.resources.ic_skip_next
import app.liora.core.designsystem.resources.ic_swap_horiz
import app.liora.core.designsystem.resources.ic_timer
import app.liora.core.designsystem.resources.ic_today
import app.liora.core.designsystem.resources.ic_trending_down
import app.liora.core.designsystem.resources.ic_trending_up
import app.liora.core.designsystem.resources.ic_trophy
import app.liora.core.designsystem.resources.ic_view_agenda
import app.liora.core.designsystem.resources.ic_visibility_off
import app.liora.core.designsystem.resources.ic_warning
import org.jetbrains.compose.resources.DrawableResource

/** Material Symbols (Rounded) used across the app. Source: google/material-design-icons, Apache 2.0. */
object LioraIcons {
    val Train: DrawableResource = Res.drawable.ic_fitness_center
    val History: DrawableResource = Res.drawable.ic_history
    val Progress: DrawableResource = Res.drawable.ic_monitoring
    val Exercises: DrawableResource = Res.drawable.ic_menu_book
    val Exercise: DrawableResource = Res.drawable.ic_exercise
    val Body: DrawableResource = Res.drawable.ic_monitor_weight
    val Settings: DrawableResource = Res.drawable.ic_settings
    val Timer: DrawableResource = Res.drawable.ic_timer
    val Search: DrawableResource = Res.drawable.ic_search

    val Add: DrawableResource = Res.drawable.ic_add
    val Back: DrawableResource = Res.drawable.ic_arrow_back
    val Check: DrawableResource = Res.drawable.ic_check
    val ChevronLeft: DrawableResource = Res.drawable.ic_chevron_left
    val ChevronRight: DrawableResource = Res.drawable.ic_chevron_right
    val Close: DrawableResource = Res.drawable.ic_close
    val Delete: DrawableResource = Res.drawable.ic_delete
    val ExpandUp: DrawableResource = Res.drawable.ic_keyboard_arrow_up
    val ExpandDown: DrawableResource = Res.drawable.ic_keyboard_arrow_down
    val Play: DrawableResource = Res.drawable.ic_play_arrow
    val Edit: DrawableResource = Res.drawable.ic_edit
    val More: DrawableResource = Res.drawable.ic_more_vert
    val DropDown: DrawableResource = Res.drawable.ic_arrow_drop_down
    val Hidden: DrawableResource = Res.drawable.ic_visibility_off
    val DragHandle: DrawableResource = Res.drawable.ic_drag_indicator
    val Folder: DrawableResource = Res.drawable.ic_folder
    val Superset: DrawableResource = Res.drawable.ic_link
    val Backspace: DrawableResource = Res.drawable.ic_backspace
    val Decrease: DrawableResource = Res.drawable.ic_remove
    val HideKeyboard: DrawableResource = Res.drawable.ic_keyboard_hide
    val Next: DrawableResource = Res.drawable.ic_arrow_forward
    val Replace: DrawableResource = Res.drawable.ic_swap_horiz
    val Reorder: DrawableResource = Res.drawable.ic_reorder
    val Skip: DrawableResource = Res.drawable.ic_skip_next
    val Record: DrawableResource = Res.drawable.ic_trophy
    val Calendar: DrawableResource = Res.drawable.ic_calendar_month
    val ListView: DrawableResource = Res.drawable.ic_view_agenda
    val Repeat: DrawableResource = Res.drawable.ic_replay
    val Camera: DrawableResource = Res.drawable.ic_photo_camera
    val Photos: DrawableResource = Res.drawable.ic_photo_library
    val Compare: DrawableResource = Res.drawable.ic_compare

    /** The exercise's own note, pinned wherever the exercise appears. */
    val Pin: DrawableResource = Res.drawable.ic_keep

    /** A note for one workout only. */
    val Today: DrawableResource = Res.drawable.ic_today

    /** Progression takes the weight up a step. */
    val StepUp: DrawableResource = Res.drawable.ic_trending_up

    /** Progression takes the weight down a step. */
    val StepDown: DrawableResource = Res.drawable.ic_trending_down

    /** Something worth a second look, such as a big jump in weight. */
    val Warning: DrawableResource = Res.drawable.ic_warning

    /** A newer Liora to download. */
    val Download: DrawableResource = Res.drawable.ic_download

    /** Google Drive, as a place to sync with. */
    val Cloud: DrawableResource = Res.drawable.ic_cloud

    /** The user's own server. */
    val Server: DrawableResource = Res.drawable.ic_dns
    val ScanCode: DrawableResource = Res.drawable.ic_qr_code_scanner
}
