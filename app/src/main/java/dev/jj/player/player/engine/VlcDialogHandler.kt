package dev.jj.player.player.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.videolan.libvlc.Dialog

sealed interface ActiveVlcDialog {
    data class Login(
        val dialog: Dialog.LoginDialog,
        val title: String,
        val text: String,
        val defaultUsername: String,
        val askStore: Boolean
    ) : ActiveVlcDialog

    data class Question(
        val dialog: Dialog.QuestionDialog,
        val title: String,
        val text: String,
        val cancelText: String?,
        val action1Text: String?,
        val action2Text: String?
    ) : ActiveVlcDialog

    data class Error(
        val title: String,
        val text: String
    ) : ActiveVlcDialog
}

class VlcDialogHandler : Dialog.Callbacks {

    private val _activeDialog = MutableStateFlow<ActiveVlcDialog?>(null)
    val activeDialog: StateFlow<ActiveVlcDialog?> = _activeDialog.asStateFlow()

    // An input may reach EOF after its authentication prompt has been dismissed.
    internal var interactivePromptShown = false
        private set

    override fun onDisplay(dialog: Dialog.ErrorMessage) {
        _activeDialog.value = ActiveVlcDialog.Error(
            title = dialog.title ?: "Error",
            text = dialog.text ?: ""
        )
    }

    override fun onDisplay(dialog: Dialog.LoginDialog) {
        interactivePromptShown = true
        _activeDialog.value = ActiveVlcDialog.Login(
            dialog = dialog,
            title = dialog.title ?: "Login",
            text = dialog.text ?: "",
            defaultUsername = dialog.defaultUsername ?: "",
            askStore = dialog.asksStore()
        )
    }

    override fun onDisplay(dialog: Dialog.QuestionDialog) {
        interactivePromptShown = true
        _activeDialog.value = ActiveVlcDialog.Question(
            dialog = dialog,
            title = dialog.title ?: "Question",
            text = dialog.text ?: "",
            cancelText = dialog.cancelText,
            action1Text = dialog.action1Text,
            action2Text = dialog.action2Text
        )
    }

    override fun onDisplay(dialog: Dialog.ProgressDialog) {
        // Progress dialogs are not surfaced modally in MVP.
    }

    override fun onCanceled(dialog: Dialog) {
        val current = _activeDialog.value
        val matches = when (current) {
            is ActiveVlcDialog.Login -> current.dialog == dialog
            is ActiveVlcDialog.Question -> current.dialog == dialog
            else -> false
        }
        if (matches) {
            _activeDialog.value = null
        }
    }

    override fun onProgressUpdate(dialog: Dialog.ProgressDialog) {
        // No-op in MVP.
    }

    fun clearError() {
        if (_activeDialog.value is ActiveVlcDialog.Error) _activeDialog.value = null
    }

    internal fun resetInteractivePromptHistory() {
        interactivePromptShown = false
    }

    fun dismissCurrent() {
        when (val current = _activeDialog.value) {
            is ActiveVlcDialog.Login -> current.dialog.dismiss()
            is ActiveVlcDialog.Question -> current.dialog.dismiss()
            is ActiveVlcDialog.Error, null -> Unit
        }
        _activeDialog.value = null
    }

    fun submitLogin(username: String, password: String, store: Boolean) {
        val current = _activeDialog.value as? ActiveVlcDialog.Login ?: return
        current.dialog.postLogin(username, password, store)
        _activeDialog.value = null
    }

    fun postQuestionAction(which: Int) {
        val current = _activeDialog.value as? ActiveVlcDialog.Question ?: return
        current.dialog.postAction(which)
        _activeDialog.value = null
    }
}
