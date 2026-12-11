package com.applemusic.android.ui.auth

import android.content.Context
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * Recuerda en el dispositivo el Apple ID (correo o teléfono) con el que se inició sesión la última vez,
 * para que el siguiente inicio de sesión salte el paso del correo y llegue directo a la contraseña.
 * Nunca se guarda la contraseña.
 */
internal object AppleIdMemory {
    private const val PREFS = "liramu_apple_sign_in"
    private const val KEY_APPLE_ID = "last_apple_id"

    fun get(context: Context): String =
        prefs(context).getString(KEY_APPLE_ID, null).orEmpty()

    fun save(context: Context, appleId: String) {
        val clean = appleId.trim()
        if (!isPlausible(clean)) return
        prefs(context).edit().putString(KEY_APPLE_ID, clean).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_APPLE_ID).apply()
    }

    private fun isPlausible(value: String): Boolean =
        value.length in 3..254 && value.none { it.isISOControl() }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Ayuda dentro del formulario de Apple (un iframe de *.apple.com que la web de Apple Music abre encima):
 * - si hay un Apple ID recordado, lo escribe y pulsa "Continuar" una sola vez, para caer directo en la contraseña;
 * - cuando aparece el campo de contraseña, avisa a la app (y le pasa el Apple ID escrito) y pone el foco ahí.
 *
 * Usa scripts de inicio de documento de androidx.webkit porque el formulario vive en un iframe de otro origen,
 * donde evaluateJavascript() no llega. Si el WebView del teléfono no lo soporta, no hace nada y el inicio
 * de sesión sigue funcionando como antes (pidiendo el correo).
 */
internal object AppleIdFormHelper {
    const val BRIDGE_NAME = "LiramuAppleId"
    private val APPLE_ORIGINS = setOf("https://*.apple.com")

    fun install(
        webView: WebView,
        rememberedAppleId: String,
        onPasswordStep: (appleId: String) -> Unit
    ): Boolean {
        val supported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        if (!supported) return false
        return runCatching {
            WebViewCompat.addWebMessageListener(
                webView,
                BRIDGE_NAME,
                APPLE_ORIGINS
            ) { _, message, _, _, _ ->
                val data = message.data ?: return@addWebMessageListener
                val json = runCatching { JSONObject(data) }.getOrNull() ?: return@addWebMessageListener
                if (json.optString("type") == "passwordStep") {
                    onPasswordStep(json.optString("appleId").trim())
                }
            }
            WebViewCompat.addDocumentStartJavaScript(
                webView,
                buildFrameScript(rememberedAppleId),
                APPLE_ORIGINS
            )
            true
        }.getOrDefault(false)
    }

    internal fun buildFrameScript(rememberedAppleId: String): String =
        FRAME_SCRIPT_TEMPLATE.replace("__REMEMBERED__", JSONObject.quote(rememberedAppleId.trim()))

    private val FRAME_SCRIPT_TEMPLATE = """
        (function () {
          try { if (window.top === window) return; } catch (e) {}
          if (window.__liramuAppleIdHelper) return;
          window.__liramuAppleIdHelper = true;
          var REMEMBERED = __REMEMBERED__;
          var autoFillDone = false;
          var reportedPassword = false;
          var lastAccount = '';
          try {
            autoFillDone = sessionStorage.getItem('liramuAutoFill') === '1';
            lastAccount = sessionStorage.getItem('liramuLastAccount') || '';
          } catch (e) {}

          function post(obj) {
            try { if (window.$BRIDGE_NAME) $BRIDGE_NAME.postMessage(JSON.stringify(obj)); } catch (e) {}
          }
          function shown(el) {
            if (!el) return false;
            var r = el.getBoundingClientRect();
            return r.width > 0 && r.height > 0;
          }
          function visible(selector) {
            return Array.prototype.filter.call(document.querySelectorAll(selector), shown);
          }
          function passwordField() {
            var p = visible('input[type="password"]');
            return p.length ? p[0] : null;
          }
          function accountField() {
            var a = visible('input[type="email"], input[autocomplete~="username"], input#account_name_text_field, input[name="accountName"]');
            if (a.length) return a[0];
            if (passwordField()) return null;
            var t = visible('input[type="text"], input[type="tel"], input:not([type])');
            return t.length === 1 ? t[0] : null;
          }
          function remember(value) {
            lastAccount = (value || '').trim();
            try { sessionStorage.setItem('liramuLastAccount', lastAccount); } catch (e) {}
          }
          function setValue(el, value) {
            var d = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
            try { el.focus(); } catch (e) {}
            if (d && d.set) d.set.call(el, value); else el.value = value;
            el.dispatchEvent(new Event('input', { bubbles: true }));
            el.dispatchEvent(new Event('change', { bubbles: true }));
          }
          function continueButton(field) {
            var scope = (field && field.form) || document;
            var b = scope.querySelector('button[type="submit"], #sign-in, button[id*="continue"]');
            if (b && shown(b)) return b;
            var buttons = visible('button');
            for (var i = 0; i < buttons.length; i++) {
              var text = (buttons[i].textContent || '').trim().toLowerCase();
              if (/^(continuar|continue|siguiente|next)$/.test(text)) return buttons[i];
            }
            return null;
          }
          function tryAutoFill(field) {
            if (autoFillDone || !REMEMBERED || field.value) return;
            autoFillDone = true;
            try { sessionStorage.setItem('liramuAutoFill', '1'); } catch (e) {}
            setValue(field, REMEMBERED);
            remember(REMEMBERED);
            setTimeout(function () {
              var b = continueButton(field);
              if (b && !b.disabled) { b.click(); return; }
              if (field.form && field.form.requestSubmit) { try { field.form.requestSubmit(); } catch (e) {} }
            }, 400);
          }

          document.addEventListener('input', function (e) {
            var t = e.target;
            if (t && t.tagName === 'INPUT' && t.type !== 'password' && t === accountField()) remember(t.value);
          }, true);

          function tick() {
            var f = accountField();
            if (f) {
              if (f.value) remember(f.value);
              tryAutoFill(f);
            }
            var p = passwordField();
            if (p && !reportedPassword) {
              reportedPassword = true;
              post({ type: 'passwordStep', appleId: lastAccount });
              setTimeout(function () { try { if (document.activeElement !== p) p.focus(); } catch (e) {} }, 150);
            } else if (!p) {
              reportedPassword = false;
            }
            setTimeout(tick, 300);
          }
          if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', tick);
          else tick();
        })();
    """.trimIndent()
}
