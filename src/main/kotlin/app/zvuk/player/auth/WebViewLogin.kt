package app.zvuk.player.auth

import app.zvuk.player.api.LoginImportResult
import app.zvuk.player.api.ZvukApi
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.geometry.Insets
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ProgressBar
import javafx.scene.layout.BorderPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.web.WebView
import javafx.stage.Stage
import kotlin.concurrent.thread

object WebViewLogin {
    @Volatile
    private var stage: Stage? = null

    fun open(importSession: (String?, List<app.zvuk.player.api.SessionCookie>) -> LoginImportResult, onResult: (Result<LoginImportResult>) -> Unit) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater { open(importSession, onResult) }
            return
        }
        stage?.close()

        val webView = WebView().apply {
            engine.userAgent = ZvukApi.USER_AGENT
            engine.load(LOGIN_URL)
        }
        val status = Label("Войдите на id.zvuk.com. Капчу нужно пройти вручную, затем дождитесь завершения входа.")
        val progress = ProgressBar().apply {
            maxWidth = Double.MAX_VALUE
            HBox.setHgrow(this, Priority.ALWAYS)
        }
        val apply = Button("Применить вход")
        val back = Button("←")
        val forward = Button("→")
        val systemBrowser = Button("Системный браузер")

        back.setOnAction { runCatching { webView.engine.executeScript("history.back()") } }
        forward.setOnAction { runCatching { webView.engine.executeScript("history.forward()") } }
        apply.setOnAction {
            apply.isDisable = true
            status.text = "Проверяю сессию…"
            val token = runCatching {
                webView.engine.executeScript(
                    "(() => { try { return window.localStorage.getItem('token'); } catch (e) { return null; } })()"
                ) as? String
            }.getOrNull()
            thread(name = "zvuk-webview-session", isDaemon = true) {
                val result = runCatching { importSession(token, emptyList()) }
                Platform.runLater {
                    apply.isDisable = false
                    result.onSuccess { session ->
                        stage?.close()
                        stage = null
                        onResult(Result.success(session))
                    }.onFailure { error ->
                        status.text = error.message ?: "Не удалось применить вход"
                    }
                }
            }
        }
        systemBrowser.setOnAction {
            close()
            SystemBrowserLogin.open(importSession, onResult)
        }

        webView.engine.loadWorker.stateProperty().addListener { _, _, state ->
            progress.isVisible = state == Worker.State.RUNNING
            when (state) {
                Worker.State.SUCCEEDED -> {
                    if (webView.engine.location.contains("zvuk.com")) {
                        status.text = "После входа нажмите «Применить вход»."
                    }
                }
                Worker.State.FAILED -> status.text = "Страница не загрузилась. Проверьте интернет."
                else -> Unit
            }
        }

        val toolbar = HBox(8.0, back, forward, status, progress, systemBrowser, apply).apply {
            padding = Insets(10.0, 12.0, 10.0, 12.0)
            style = "-fx-background-color: #1b1b1f; -fx-alignment: center-left;"
            status.style = "-fx-text-fill: #e6e1e5;"
        }
        HBox.setHgrow(status, Priority.ALWAYS)

        val root = BorderPane().apply {
            center = webView
            top = toolbar
            style = "-fx-background-color: #141418;"
        }
        val loginStage = Stage().apply {
            title = "Вход в Звук · WebView"
            scene = Scene(root, 1040.0, 760.0)
            setOnHidden { if (stage === this) stage = null }
        }
        stage = loginStage
        loginStage.show()
        webView.requestFocus()
    }

    fun close() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater { close() }
            return
        }
        stage?.close()
        stage = null
    }

    private const val LOGIN_URL = "https://id.zvuk.com/"
}
