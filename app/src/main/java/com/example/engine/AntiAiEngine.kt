package com.example.engine

import com.example.model.RemoteRules
import com.example.model.ShieldSettings
import org.json.JSONArray
import org.json.JSONObject

/**
 * Motor JavaScript injetável em tempo real para WebView Android.
 *
 * Arquitetura em cascata:
 * - Polimento Nativo: CSS anti-"Abra no App" + overscroll-behavior-y: none
 * - Nível 1 (0ms): Etiquetas oficiais (aiLabels), lista negra (blockedProfiles), hashtags/padrões (aiHashtags)
 * - Nível 2 (On-Device ONNX): IntersectionObserver com delay >350ms envia CHECK_IMAGE para o detector nativo
 * - Função global window.__aiShieldBlockPost(postId, confidence) chamada pelo Kotlin após inferência ONNX
 */
object AntiAiEngine {

    const val CHROME_MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"

    const val BRIDGE_NAME = "EscudoBridge"

    fun buildConfigJson(settings: ShieldSettings, rules: RemoteRules): String {
        val obj = JSONObject()
        obj.put("enabled", settings.isShieldActive)
        obj.put("hideCompletely", settings.hideCompletely)
        obj.put("useBlacklist", settings.blockKnownSpamProfiles)
        obj.put("blockAdsEnabled", settings.blockAdsEnabled)
        obj.put("localAiEnabled", settings.localAiEnabled)

        val mergedBlacklist = (rules.blockedProfiles + settings.blacklistedProfiles)
            .map { it.trim().removePrefix("@").lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()

        obj.put("blacklist", JSONArray(mergedBlacklist))
        obj.put("dislikedTopics", JSONArray(settings.dislikedTopics.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()))
        obj.put("aiLabels", JSONArray(rules.aiLabels.map { it.trim().lowercase() }.filter { it.isNotEmpty() }))
        obj.put("aiHashtags", JSONArray(rules.aiHashtags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }))

        val selectorsJson = JSONObject()
        rules.selectors.forEach { (hostKey, list) ->
            selectorsJson.put(hostKey.lowercase(), JSONArray(list))
        }
        obj.put("selectors", selectorsJson)
        return obj.toString()
    }

    fun buildUpdateConfigScript(settings: ShieldSettings, rules: RemoteRules): String {
        val configJson = buildConfigJson(settings, rules)
        return """
            (function() {
              try {
                if (window.__ESCUDO_ANTI_IA__ && typeof window.__ESCUDO_ANTI_IA__.updateConfig === 'function') {
                  window.__ESCUDO_ANTI_IA__.updateConfig($configJson);
                }
              } catch (e) {}
            })();
        """.trimIndent()
    }

    fun buildBlockPostByIdScript(postId: String, confidence: Float): String {
        val safeId = JSONObject.quote(postId)
        val clamped = confidence.coerceIn(0f, 1f)
        return """
            (function() {
              try {
                if (typeof window.__aiShieldBlockPost === 'function') {
                  window.__aiShieldBlockPost($safeId, $clamped);
                }
              } catch (e) {}
            })();
        """.trimIndent()
    }

    fun buildRescanScript(): String = """
        (function() {
          try {
            if (window.__ESCUDO_ANTI_IA__ && typeof window.__ESCUDO_ANTI_IA__.rescan === 'function') {
              window.__ESCUDO_ANTI_IA__.rescan(true);
            }
          } catch (e) {}
        })();
    """.trimIndent()

    fun buildEnterMarkModeScript(): String = """
        (function() {
          try {
            if (window.__ESCUDO_ANTI_IA__ && typeof window.__ESCUDO_ANTI_IA__.enterMarkMode === 'function') {
              window.__ESCUDO_ANTI_IA__.enterMarkMode();
            }
          } catch (e) {}
        })();
    """.trimIndent()

    fun buildExitMarkModeScript(): String = """
        (function() {
          try {
            if (window.__ESCUDO_ANTI_IA__ && typeof window.__ESCUDO_ANTI_IA__.exitMarkMode === 'function') {
              window.__ESCUDO_ANTI_IA__.exitMarkMode();
            }
          } catch (e) {}
        })();
    """.trimIndent()

    fun buildMarkVisibleVideoScript(): String = """
        (function() {
          try {
            if (window.__ESCUDO_ANTI_IA__ && typeof window.__ESCUDO_ANTI_IA__.markVisibleVideoAsAi === 'function') {
              return window.__ESCUDO_ANTI_IA__.markVisibleVideoAsAi();
            }
          } catch (e) {}
          return false;
        })();
    """.trimIndent()

    fun buildDislikeVisibleVideoScript(): String = """
        (function() {
          try {
            if (window.__ESCUDO_ANTI_IA__ && typeof window.__ESCUDO_ANTI_IA__.dislikeVisibleVideo === 'function') {
              return window.__ESCUDO_ANTI_IA__.dislikeVisibleVideo();
            }
          } catch (e) {}
          return false;
        })();
    """.trimIndent()

    fun buildInjectionScript(settings: ShieldSettings, rules: RemoteRules): String {
        val initialConfigJson = buildConfigJson(settings, rules)
        return """
            (function() {
              var INITIAL_CONFIG = $initialConfigJson;

              // Alias de compatibilidade com pontes ReactNativeWebView
              if (!window.ReactNativeWebView && window.$BRIDGE_NAME) {
                window.ReactNativeWebView = window.$BRIDGE_NAME;
              }

              function postToApp(payload) {
                try {
                  var raw = JSON.stringify(payload);
                  if (window.$BRIDGE_NAME && typeof window.$BRIDGE_NAME.postMessage === 'function') {
                    window.$BRIDGE_NAME.postMessage(raw);
                  }
                } catch (err) {}
              }

              if (window.__ESCUDO_ANTI_IA__) {
                window.__ESCUDO_ANTI_IA__.updateConfig(INITIAL_CONFIG);
                return;
              }

              var state = {
                config: INITIAL_CONFIG,
                observer: null,
                intersectionObserver: null,
                debounceTimer: null,
                intervalTimer: null,
                spaHooked: false,
                postCounter: 0,
                dwellTimers: {},
                checkedImageUrls: {},
                checkedVideos: {},
                postRegistry: {},
                lastStatusSig: '',
                inYouTubeAdBreak: false,
                prevYouTubeMuted: false,
                markModeActive: false,
                markHoverEl: null,
                blockedShortKeys: {},
                lastSkippedUrl: '',
                skipCooldownUntil: 0,
                autoSkipCooldownUntil: 0,
                lastScrollY: 0,
                scrollDir: 1
              };

              var SPAM_PHRASES = [
                'prompt usado:',
                'prompt:',
                'created with midjourney',
                'feito no midjourney',
                'gerado no midjourney',
                'feito com sora',
                'generated with sora',
                'sora 2',
                'veo 3',
                'veo3',
                'google veo',
                'kling ai',
                'hailuo ai',
                'minimax',
                'luma dream',
                'runway gen',
                'made in runway',
                'feito com ia',
                'gerado por ia',
                'gerado com ia',
                'criado com ia',
                'voz de ia',
                'narrado por ia',
                'avatar de ia',
                'música de ia',
                'musica de ia',
                'vídeo de ia',
                'video de ia',
                'feito com heygen',
                'elevenlabs',
                'comfyui',
                'comment "prompt"',
                'comente "prompt"',
                'follow for daily ai',
                'siga para mais ia'
              ];

              var SPONSORED_EXACT_LABELS = [
                'patrocinado',
                'patrocinada',
                'sponsored',
                'anúncio',
                'anuncio',
                'publicidade',
                'publi',
                'parceria paga',
                'paid partnership',
                'promoção paga',
                'promocao paga',
                'paid promotion',
                'conteúdo pago',
                'conteudo pago',
                'conteúdo patrocinado',
                'conteudo patrocinado',
                'conteúdo de marca',
                'branded content',
                'promoted',
                'promovido',
                'promovida',
                'ad',
                'ads',
                'tiktok shop',
                'shop now',
                'comprar agora'
              ];

              var PAID_PROMO_PHRASES = [
                'inclui promoção paga',
                'inclui promocao paga',
                'contém promoção paga',
                'contem promocao paga',
                'contains paid promotion',
                'includes paid promotion',
                'paid promotion',
                'promoção paga',
                'promocao paga',
                'parceria paga com',
                'em parceria paga',
                'paid partnership with',
                'conteúdo patrocinado',
                'conteudo patrocinado',
                'post patrocinado',
                'vídeo patrocinado',
                'video patrocinado',
                'oferta patrocinada',
                'anúncio patrocinado',
                'anuncio patrocinado',
                'link de afiliado',
                'affiliate link',
                'use meu cupom',
                '#publi',
                '#publicidade',
                '#parceriapaga',
                '#paidpartnership',
                '#promocaopaga',
                '#patrocinado',
                '#sponsored'
              ];

              var APP_BANNER_PHRASES = [
                'abrir no app',
                'abra no app',
                'abrir o app',
                'usar o app',
                'usar no app',
                'use o app',
                'continuar no app',
                'instalar o app',
                'baixar o app',
                'obter o app',
                'abrir aplicativo',
                'open in app',
                'open app',
                'use the app',
                'get the app',
                'continue in app',
                'switch to the app',
                'download the app',
                'get instagram',
                'open tiktok',
                'get tiktok',
                'open in x',
                'use the x app',
                'open in facebook',
                'get facebook app'
              ];

              function getSelectorsForHost() {
                var host = (window.location.hostname || '').toLowerCase();
                var map = state.config.selectors || {};
                if (host.indexOf('instagram.com') !== -1 && map.instagram) return map.instagram;
                if ((host.indexOf('x.com') !== -1 || host.indexOf('twitter.com') !== -1) && map.x) return map.x;
                if (host.indexOf('youtube.com') !== -1 && map.youtube) return map.youtube;
                if (host.indexOf('facebook.com') !== -1 && map.facebook) return map.facebook;
                if (host.indexOf('tiktok.com') !== -1 && map.tiktok) return map.tiktok;
                return map['default'] || ['[data-anti-ai-post="true"]', 'article'];
              }

              function injectStylesOnce() {
                if (document.getElementById('escudo-anti-ai-style')) return;
                var style = document.createElement('style');
                style.id = 'escudo-anti-ai-style';
                style.textContent = [
                  'html, body { overscroll-behavior-y: none !important; -webkit-overflow-scrolling: touch; }',
                  '.escudo-placeholder {',
                  '  display: flex;',
                  '  align-items: center;',
                  '  justify-content: space-between;',
                  '  gap: 12px;',
                  '  padding: 13px 15px;',
                  '  margin: 8px 12px;',
                  '  border-radius: 14px;',
                  '  background: linear-gradient(135deg, #111923 0%, #172230 100%);',
                  '  border: 1px solid rgba(16, 185, 129, 0.38);',
                  '  color: #E2E8F0;',
                  '  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;',
                  '  font-size: 13px;',
                  '  line-height: 1.35;',
                  '  cursor: pointer;',
                  '  box-sizing: border-box;',
                  '  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.32);',
                  '  -webkit-tap-highlight-color: transparent;',
                  '}',
                  '.escudo-placeholder-left { display: flex; align-items: center; gap: 10px; min-width: 0; }',
                  '.escudo-placeholder-icon {',
                  '  width: 30px; height: 30px; border-radius: 9px;',
                  '  background: rgba(16, 185, 129, 0.16);',
                  '  display: flex; align-items: center; justify-content: center;',
                  '  flex-shrink: 0; font-size: 15px;',
                  '}',
                  '.escudo-placeholder-title { font-weight: 600; color: #F1F5F9; font-size: 13px; }',
                  '.escudo-placeholder-sub { font-size: 11px; color: #94A3B8; margin-top: 2px; }',
                  '.escudo-placeholder-tag {',
                  '  font-size: 10px; font-weight: 700; letter-spacing: 0.4px; text-transform: uppercase;',
                  '  color: #34D399; background: rgba(16, 185, 129, 0.14);',
                  '  border: 1px solid rgba(16, 185, 129, 0.28);',
                  '  padding: 4px 8px; border-radius: 999px; flex-shrink: 0;',
                  '}',
                  '.escudo-placeholder-ad {',
                  '  border-color: rgba(245, 158, 11, 0.45);',
                  '}',
                  '.escudo-placeholder-ad .escudo-placeholder-icon { background: rgba(245, 158, 11, 0.16); }',
                  '.escudo-placeholder-ad .escudo-placeholder-tag {',
                  '  color: #FBBF24; background: rgba(245, 158, 11, 0.14); border-color: rgba(245, 158, 11, 0.3);',
                  '}',
                  '.escudo-placeholder-actions { display: flex; align-items: center; gap: 6px; flex-shrink: 0; }',
                  '.escudo-not-ai-btn {',
                  '  font-size: 10px; font-weight: 700; color: #E2E8F0;',
                  '  background: rgba(148, 163, 184, 0.18); border: 1px solid rgba(148, 163, 184, 0.35);',
                  '  border-radius: 999px; padding: 4px 8px; cursor: pointer;',
                  '}',
                  '.escudo-mark-highlight {',
                  '  outline: 3px solid #F59E0B !important;',
                  '  outline-offset: -3px !important;',
                  '  box-shadow: 0 0 0 4px rgba(245, 158, 11, 0.25) !important;',
                  '}',
                  '.escudo-hidden-node { display: none !important; }',
                  'a[href*="intent://"], a[href*="itunes.apple.com"], a[href*="play.google.com/store/apps"],',
                  '[data-testid="bottomBar"] a[href*="apps.apple.com"],',
                  '[id*="smartbanner"], .smartbanner, #mobile-app-banner, [data-e2e="app-banner"],',
                  'div[class*="DivOpenApp"], div[class*="AppBanner"], div[class*="InstallApp"],',
                  'div[class*="OpenInApp"], div[class*="open-in-app"], div[class*="m-app-banner"],',
                  'ytm-app-promo-banner-renderer, [data-anti-ai-promo="true"]',
                  '{ display: none !important; visibility: hidden !important; height: 0 !important; min-height: 0 !important; margin: 0 !important; padding: 0 !important; pointer-events: none !important; }',
                  'html[data-escudo-adblock="1"] ytm-promoted-sparkles-web-renderer,',
                  'html[data-escudo-adblock="1"] ytm-promoted-video-renderer,',
                  'html[data-escudo-adblock="1"] ytm-companion-ad-renderer,',
                  'html[data-escudo-adblock="1"] ytm-in-feed-ad-layout-renderer,',
                  'html[data-escudo-adblock="1"] ytm-ad-slot-renderer,',
                  'html[data-escudo-adblock="1"] ytm-statement-banner-renderer,',
                  'html[data-escudo-adblock="1"] ytm-action-companion-ad-renderer,',
                  'html[data-escudo-adblock="1"] ytm-brand-video-shelf-renderer,',
                  'html[data-escudo-adblock="1"] ytd-ad-slot-renderer,',
                  'html[data-escudo-adblock="1"] ytd-in-feed-ad-layout-renderer,',
                  'html[data-escudo-adblock="1"] ytd-promoted-sparkles-web-renderer,',
                  'html[data-escudo-adblock="1"] ytd-banner-promo-renderer,',
                  'html[data-escudo-adblock="1"] ytm-paid-content-overlay-renderer,',
                  'html[data-escudo-adblock="1"] ytd-paid-content-overlay-renderer,',
                  'html[data-escudo-adblock="1"] .ytp-paid-content-overlay,',
                  'html[data-escudo-adblock="1"] [class*="paid-content-overlay"],',
                  'html[data-escudo-adblock="1"] .ytp-ad-overlay-container,',
                  'html[data-escudo-adblock="1"] .ytp-ad-module,',
                  'html[data-escudo-adblock="1"] .ytp-ad-image-overlay,',
                  'html[data-escudo-adblock="1"] ad-slot-renderer,',
                  'html[data-escudo-adblock="1"] ins.adsbygoogle,',
                  'html[data-escudo-adblock="1"] .adsbygoogle,',
                  'html[data-escudo-adblock="1"] div[class*="adsbygoogle"],',
                  'html[data-escudo-adblock="1"] div[id^="aswift_"],',
                  'html[data-escudo-adblock="1"] iframe[id^="aswift_"],',
                  'html[data-escudo-adblock="1"] iframe[name^="aswift_"],',
                  'html[data-escudo-adblock="1"] iframe[id^="google_ads_iframe"],',
                  'html[data-escudo-adblock="1"] div[id^="google_ads_iframe"],',
                  'html[data-escudo-adblock="1"] div[data-google-query-id],',
                  'html[data-escudo-adblock="1"] [data-ad-client],',
                  'html[data-escudo-adblock="1"] [data-ad-format],',
                  'html[data-escudo-adblock="1"] [id^="div-gpt-ad"],',
                  'html[data-escudo-adblock="1"] [id*="google_ads"],',
                  'html[data-escudo-adblock="1"] iframe[src*="doubleclick"],',
                  'html[data-escudo-adblock="1"] iframe[src*="googlesyndication"],',
                  'html[data-escudo-adblock="1"] iframe[src*="googleadservices"],',
                  'html[data-escudo-adblock="1"] [data-ad-slot],',
                  'html[data-escudo-adblock="1"] amp-ad,',
                  'html[data-escudo-adblock="1"] amp-auto-ads,',
                  'html[data-escudo-adblock="1"] amp-embed,',
                  'html[data-escudo-adblock="1"] .taboola-widget,',
                  'html[data-escudo-adblock="1"] #taboola-below-article-thumbnails,',
                  'html[data-escudo-adblock="1"] .OUTBRAIN,',
                  'html[data-escudo-adblock="1"] [data-widget-id*="taboola"],',
                  'html[data-escudo-adblock="1"] [data-testid="placementTracking"],',
                  'html[data-escudo-adblock="1"] [data-anti-ai-ad="true"]',
                  '{ display: none !important; visibility: hidden !important; height: 0 !important; min-height: 0 !important; margin: 0 !important; padding: 0 !important; pointer-events: none !important; }'
                ].join('\n');
                (document.head || document.documentElement).appendChild(style);
              }

              function syncAdBlockAttribute() {
                try {
                  var active = !!(state.config.enabled && state.config.blockAdsEnabled);
                  document.documentElement.setAttribute('data-escudo-adblock', active ? '1' : '0');
                } catch (e) {}
              }

              function hasBannerPhrase(txt) {
                if (!txt || txt.length > 220) return false;
                var lower = txt.toLowerCase();
                for (var i = 0; i < APP_BANNER_PHRASES.length; i++) {
                  if (lower.indexOf(APP_BANNER_PHRASES[i]) !== -1) return true;
                }
                return false;
              }

              function hideAppInstallBanners() {
                try {
                  var direct = document.querySelectorAll(
                    '[data-e2e="app-banner"],[data-testid="app-install-banner"],[id*="app-banner"],' +
                    '[id*="install-banner"],[class*="DivBottomBanner"],[class*="OpenInAppBanner"],' +
                    '[class*="AppDownloadBanner"],div[data-sigil*="m-promo-banner"],[data-anti-ai-promo="true"]'
                  );
                  for (var d = 0; d < direct.length; d++) {
                    direct[d].style.setProperty('display', 'none', 'important');
                  }
                  var candidates = document.querySelectorAll('div, section, aside, header, footer');
                  var limit = Math.min(candidates.length, 280);
                  for (var i = 0; i < limit; i++) {
                    var el = candidates[i];
                    if (!el || el.getAttribute('data-escudo-banner-checked') === '1') continue;
                    var tag = el.tagName;
                    if (tag === 'BODY' || tag === 'HTML' || tag === 'MAIN') continue;
                    if (el.classList && el.classList.contains('escudo-placeholder')) continue;
                    if (el.querySelector && el.querySelector('article, input[type="password"], textarea')) continue;
                    var st = window.getComputedStyle(el);
                    if (!st) continue;
                    if (st.position !== 'fixed' && st.position !== 'sticky' && el.getAttribute('role') !== 'banner') continue;
                    var rect = el.getBoundingClientRect();
                    if (rect.height === 0 || rect.height > 170) continue;
                    if (hasBannerPhrase((el.innerText || el.textContent || '').trim())) {
                      el.style.setProperty('display', 'none', 'important');
                      el.style.setProperty('pointer-events', 'none', 'important');
                    }
                    el.setAttribute('data-escudo-banner-checked', '1');
                  }
                } catch (e) {}
              }

              var lastSentTheme = '';
              function parseRgbToHex(rgb) {
                if (!rgb) return null;
                rgb = rgb.trim();
                if (rgb.charAt(0) === '#') {
                  if (rgb.length === 4) return '#' + rgb[1] + rgb[1] + rgb[2] + rgb[2] + rgb[3] + rgb[3];
                  return rgb.length === 7 ? rgb : null;
                }
                var m = rgb.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([0-9.]+))?\)/);
                if (!m) return null;
                var alpha = m[4] !== undefined ? parseFloat(m[4]) : 1;
                if (alpha < 0.5) return null;
                function toHex(n) {
                  var h = Math.max(0, Math.min(255, parseInt(n, 10))).toString(16);
                  return h.length === 1 ? '0' + h : h;
                }
                return '#' + toHex(m[1]) + toHex(m[2]) + toHex(m[3]);
              }

              function isLightHex(hex) {
                if (!hex || hex.length !== 7) return false;
                var r = parseInt(hex.substr(1, 2), 16);
                var g = parseInt(hex.substr(3, 2), 16);
                var b = parseInt(hex.substr(5, 2), 16);
                return (0.299 * r + 0.587 * g + 0.114 * b) / 255 > 0.62;
              }

              function detectAndPostThemeColor() {
                try {
                  var hex = null;
                  var meta = document.querySelector('meta[name="theme-color"]:not([media*="light"])') ||
                             document.querySelector('meta[name="theme-color"]');
                  if (meta) hex = parseRgbToHex(meta.getAttribute('content'));
                  if (!hex && document.body) hex = parseRgbToHex(window.getComputedStyle(document.body).backgroundColor);
                  if (!hex && document.documentElement) hex = parseRgbToHex(window.getComputedStyle(document.documentElement).backgroundColor);
                  if (!hex) return;
                  var isLight = isLightHex(hex);
                  var sig = hex + ':' + isLight;
                  if (sig === lastSentTheme) return;
                  lastSentTheme = sig;
                  postToApp({ type: 'THEME_COLOR', color: hex.toUpperCase(), isLight: isLight });
                } catch (e) {}
              }

              function collectSearchableText(el) {
                var parts = [];
                var text = (el.innerText || el.textContent || '');
                if (text) parts.push(text);
                var aria = el.getAttribute && el.getAttribute('aria-label');
                if (aria) parts.push(aria);
                var labeled = el.querySelectorAll('[aria-label], img[alt], a[href]');
                var max = Math.min(labeled.length, 40);
                for (var i = 0; i < max; i++) {
                  var node = labeled[i];
                  var a = node.getAttribute('aria-label');
                  if (a) parts.push(a);
                  var alt = node.getAttribute('alt');
                  if (alt) parts.push(alt);
                  var href = node.getAttribute('href');
                  if (href) parts.push(href);
                }
                return parts.join(' ').toLowerCase();
              }

              function collectAuthorSignals(el) {
                var authors = [];
                var explicit = el.getAttribute && el.getAttribute('data-author');
                if (explicit) authors.push(explicit.toLowerCase());
                var candidates = el.querySelectorAll('a[href], header, h2, h3, [data-testid="User-Name"], .author, .username');
                var max = Math.min(candidates.length, 15);
                for (var i = 0; i < max; i++) {
                  var c = candidates[i];
                  var txt = (c.innerText || c.textContent || '').trim().toLowerCase();
                  if (txt) authors.push(txt);
                  var href = (c.getAttribute('href') || '').toLowerCase();
                  if (href) authors.push(href);
                }
                return authors.join(' ');
              }

              function countEmojiSpam(rawText) {
                var markers = ['🤖', '✨', '🧠', '🎨', '⚡', '🔮', '🦾', '🚀', '💯'];
                var hits = 0;
                for (var i = 0; i < markers.length; i++) {
                  var parts = rawText.split(markers[i]);
                  if (parts.length > 1) hits += (parts.length - 1);
                }
                return hits;
              }

              function detectSponsoredAd(el) {
                if (!state.config.blockAdsEnabled) return null;
                try {
                  if (el.getAttribute && el.getAttribute('data-anti-ai-ad') === 'true') {
                    return { rule: 'AD', tag: 'Publi / Ad', title: 'Anúncio / promoção paga ocultada', reason: 'Patrocinado' };
                  }
                  if (el.querySelector && el.querySelector(
                    '[data-testid="placementTracking"], ytm-promoted-sparkles-web-renderer, ' +
                    'ytm-promoted-video-renderer, ytm-ad-slot-renderer, ytd-ad-slot-renderer, ' +
                    'ytm-paid-content-overlay-renderer, ytd-paid-content-overlay-renderer, ' +
                    '.ytp-paid-content-overlay, ins.adsbygoogle, iframe[id^="aswift_"], ' +
                    'div[data-google-query-id], [data-ad-client], [data-e2e="ad-label"], .ad-badge'
                  )) {
                    return { rule: 'AD', tag: 'AdSense / Publi', title: 'Anúncio / promoção paga ocultada', reason: 'Bloco AdSense ou pago' };
                  }

                  var rawFull = (el.innerText || el.textContent || '').toLowerCase();
                  if (rawFull) {
                    for (var p = 0; p < PAID_PROMO_PHRASES.length; p++) {
                      if (rawFull.indexOf(PAID_PROMO_PHRASES[p]) !== -1) {
                        return { rule: 'AD', tag: 'Promoção Paga', title: 'Promoção paga ocultada', reason: PAID_PROMO_PHRASES[p] };
                      }
                    }
                    if (/(^|\s)#ad(\b|$)/.test(rawFull)) {
                      return { rule: 'AD', tag: 'Publi / #ad', title: 'Promoção paga ocultada', reason: '#ad' };
                    }
                  }

                  var nodes = el.querySelectorAll('span, div, a, p, label, strong, b');
                  var limit = Math.min(nodes.length, 60);
                  for (var i = 0; i < limit; i++) {
                    var n = nodes[i];
                    if (!n) continue;
                    var aria = (n.getAttribute && n.getAttribute('aria-label') || '').trim().toLowerCase();
                    if (aria && (
                      aria === 'patrocinado' || aria === 'sponsored' || aria === 'anúncio' ||
                      aria === 'anuncio' || aria === 'publicidade' || aria === 'promoted' ||
                      aria === 'ads' || aria === 'anúncios' ||
                      aria.indexOf('patrocinado') !== -1 || aria.indexOf('sponsored') !== -1 ||
                      aria.indexOf('promoção paga') !== -1 || aria.indexOf('paid promotion') !== -1
                    ) && aria.length <= 48) {
                      return { rule: 'AD', tag: 'Anúncio', title: 'Anúncio / promoção paga ocultada', reason: aria };
                    }

                    if (n.children && n.children.length > 1) continue;
                    var t = (n.innerText || n.textContent || '').trim().toLowerCase();
                    if (!t || t.length > 32) continue;

                    for (var s = 0; s < SPONSORED_EXACT_LABELS.length; s++) {
                      var kw = SPONSORED_EXACT_LABELS[s];
                      if (t === kw) {
                        if (kw === 'ad' || kw === 'ads') {
                          var r = n.getBoundingClientRect ? n.getBoundingClientRect() : null;
                          if (r && (r.height === 0 || r.height > 28)) continue;
                        }
                        return { rule: 'AD', tag: 'Anúncio', title: 'Anúncio / promoção paga ocultada', reason: kw };
                      }
                    }

                    if (
                      t.indexOf('patrocinado') === 0 ||
                      t.indexOf('patrocinada') === 0 ||
                      t.indexOf('sponsored') === 0 ||
                      t.indexOf('publicidade') === 0 ||
                      t.indexOf('anúncio') === 0 ||
                      t.indexOf('anuncio') === 0 ||
                      t.indexOf('promoted') === 0 ||
                      t.indexOf('promoção paga') === 0 ||
                      t.indexOf('promocao paga') === 0
                    ) {
                      return { rule: 'AD', tag: 'Anúncio', title: 'Anúncio / promoção paga ocultada', reason: t };
                    }
                  }
                } catch (e) {}
                return null;
              }

              function evaluatePost(el) {
                // Camada 0: Anúncios e posts patrocinados (AdBlock DOM)
                var adVerdict = detectSponsoredAd(el);
                if (adVerdict) return adVerdict;

                var searchable = collectSearchableText(el);
                if (!searchable || searchable.length < 3) return null;

                // Camada 1A: Etiquetas Nativas oficiais
                var labels = state.config.aiLabels || [];
                for (var i = 0; i < labels.length; i++) {
                  if (labels[i] && searchable.indexOf(labels[i]) !== -1) {
                    return { rule: 'LABEL', tag: 'Etiqueta IA', reason: labels[i] };
                  }
                }

                // Camada 1B: Lista Negra (remota + local)
                if (state.config.useBlacklist && Array.isArray(state.config.blacklist)) {
                  var authorText = collectAuthorSignals(el);
                  var haystack = authorText || searchable;
                  for (var j = 0; j < state.config.blacklist.length; j++) {
                    var handle = state.config.blacklist[j];
                    if (handle && haystack.indexOf(handle) !== -1) {
                      return { rule: 'BLACKLIST', tag: 'Perfil Bloqueado', reason: '@' + handle };
                    }
                  }
                }

                // Camada 1C: Hashtags e heurística de spam sintético (texto + vídeo IA)
                var hashtags = state.config.aiHashtags || [];
                for (var k = 0; k < hashtags.length; k++) {
                  if (hashtags[k] && searchable.indexOf(hashtags[k]) !== -1) {
                    return { rule: 'HEURISTIC', tag: 'Heurística', reason: hashtags[k] };
                  }
                }
                for (var m = 0; m < SPAM_PHRASES.length; m++) {
                  if (searchable.indexOf(SPAM_PHRASES[m]) !== -1) {
                    return { rule: 'HEURISTIC', tag: 'Heurística', reason: SPAM_PHRASES[m] };
                  }
                }
                var rawText = (el.innerText || el.textContent || '');
                if (countEmojiSpam(rawText) >= 4 && (searchable.indexOf('ia') !== -1 || searchable.indexOf('ai') !== -1)) {
                  return { rule: 'HEURISTIC', tag: 'Heurística', reason: 'Padrão de emojis de bot' };
                }

                // Camada 1D: Tópicos marcados como "Não quero mais ver"
                if (Array.isArray(state.config.dislikedTopics) && state.config.dislikedTopics.length > 0) {
                  for (var dt = 0; dt < state.config.dislikedTopics.length; dt++) {
                    var topic = state.config.dislikedTopics[dt];
                    if (topic && topic.length >= 3 && searchable.indexOf(topic) !== -1) {
                      return { rule: 'DISLIKE', tag: 'Não Quero', title: 'Tipo de vídeo ocultado', reason: topic };
                    }
                  }
                }

                return null;
              }

              function captureVideoFrameDataUrl(video) {
                try {
                  if (!video || video.readyState < 2) return null;
                  var vw = video.videoWidth || 0;
                  var vh = video.videoHeight || 0;
                  if (vw < 120 || vh < 120) return null;
                  var canvas = document.createElement('canvas');
                  canvas.width = 224;
                  canvas.height = 224;
                  var ctx = canvas.getContext('2d');
                  if (!ctx) return null;
                  ctx.drawImage(video, 0, 0, 224, 224);
                  return canvas.toDataURL('image/jpeg', 0.72);
                } catch (e) {
                  // Canvas contaminado por CORS: ignora silenciosamente sem travar o feed
                  return null;
                }
              }

              function findCandidateVisual(el) {
                // 1. Poster de vídeo (Reels, Shorts, TikTok, players mobile)
                var videos = el.querySelectorAll('video');
                for (var v = 0; v < videos.length; v++) {
                  var vid = videos[v];
                  var poster = vid.getAttribute('poster') || '';
                  if (poster && poster.indexOf('http') === 0) {
                    return { type: 'url', value: poster };
                  }
                }

                // 2. Maior imagem do card (>=140px cobre thumbnails verticais mobile)
                var imgs = el.querySelectorAll('img');
                var bestUrl = null;
                var bestArea = 0;
                for (var i = 0; i < imgs.length; i++) {
                  var img = imgs[i];
                  var src = img.currentSrc || img.getAttribute('src') || '';
                  if (!src || src.indexOf('http') !== 0) continue;
                  var rect = img.getBoundingClientRect();
                  var w = Math.max(img.naturalWidth || 0, rect.width || 0);
                  var h = Math.max(img.naturalHeight || 0, rect.height || 0);
                  if (w < 140 || h < 140) continue;
                  var area = w * h;
                  if (area > bestArea) {
                    bestArea = area;
                    bestUrl = src;
                  }
                }
                if (bestUrl) return { type: 'url', value: bestUrl };

                // 3. Captura de frame ao vivo do <video> via canvas -> ONNX
                for (var fv = 0; fv < videos.length; fv++) {
                  var liveVideo = videos[fv];
                  var vKey = liveVideo.currentSrc || liveVideo.getAttribute('src') || liveVideo.getAttribute('data-escudo-vid') || '';
                  if (!vKey) {
                    vKey = 'vid_' + Math.random().toString(36).slice(2, 10);
                    liveVideo.setAttribute('data-escudo-vid', vKey);
                  }
                  if (state.checkedVideos[vKey]) continue;
                  var dataUrl = captureVideoFrameDataUrl(liveVideo);
                  if (dataUrl) {
                    state.checkedVideos[vKey] = true;
                    return { type: 'dataUrl', value: dataUrl };
                  }
                }
                return null;
              }

              function trySkipYouTubeAd() {
                if (!state.config.enabled || !state.config.blockAdsEnabled) return;
                var host = (window.location.hostname || '').toLowerCase();
                if (host.indexOf('youtube.com') === -1) return;
                try {
                  var adPlayer = document.querySelector('.html5-video-player.ad-showing, .html5-video-player.ad-interrupting, .ad-showing, .ad-interrupting');
                  var video = adPlayer ? adPlayer.querySelector('video') : document.querySelector('video');
                  if (adPlayer) {
                    if (!state.inYouTubeAdBreak) {
                      state.inYouTubeAdBreak = true;
                      if (video) state.prevYouTubeMuted = !!video.muted;
                      postToApp({
                        type: 'POST_BLOCKED',
                        count: 1,
                        rule: 'AD',
                        reason: 'Anúncio de vídeo pulado'
                      });
                    }
                    if (video) {
                      video.muted = true;
                      if (isFinite(video.duration) && video.duration > 0 && video.currentTime < video.duration - 0.5) {
                        video.currentTime = video.duration;
                      }
                    }
                    var skipButtons = document.querySelectorAll(
                      '.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, ' +
                      '.ytp-ad-skip-button-slot button, button[class*="skip-button"]'
                    );
                    for (var b = 0; b < skipButtons.length; b++) {
                      if (typeof skipButtons[b].click === 'function') skipButtons[b].click();
                    }
                  } else if (state.inYouTubeAdBreak) {
                    state.inYouTubeAdBreak = false;
                    if (video) video.muted = state.prevYouTubeMuted;
                  }
                } catch (e) {}
              }

              function isShortPlayerUrl() {
                var url = (window.location.href || '').toLowerCase();
                if (url.indexOf('/shorts') !== -1 ||
                    url.indexOf('/reels') !== -1 ||
                    url.indexOf('/reel/') !== -1 ||
                    url.indexOf('tiktok.com/@') !== -1) {
                  return true;
                }
                if (url.indexOf('tiktok.com') !== -1 &&
                    document.querySelector('[data-e2e="recommend-list-item-container"]')) {
                  return true;
                }
                return false;
              }

              function getShortKey(el) {
                try {
                  if (el) {
                    var vidAttr = (el.getAttribute && (el.getAttribute('data-video-id') || el.getAttribute('reel-id'))) || '';
                    if (vidAttr) return 'v:' + vidAttr;
                    var link = el.querySelector && el.querySelector('a[href*="/shorts/"], a[href*="/reel/"], a[href*="/reels/"], a[href*="/video/"]');
                    if (link) {
                      var href = link.getAttribute('href') || '';
                      if (href) return 'l:' + href.slice(0, 140);
                    }
                  }
                  var isCentered = true;
                  if (el && el.getBoundingClientRect) {
                    var r = el.getBoundingClientRect();
                    var vh = window.innerHeight || 800;
                    isCentered = r.height >= 120 && r.bottom > vh * 0.3 && r.top < vh * 0.7;
                  }
                  if (isCentered) {
                    var path = (window.location.pathname || '').toLowerCase();
                    if (path.indexOf('/shorts/') !== -1 || path.indexOf('/reel/') !== -1 ||
                        path.indexOf('/reels/') !== -1 || path.indexOf('/video/') !== -1) {
                      return 'p:' + path;
                    }
                  }
                } catch (e) {}
                return '';
              }

              function isShortSnapSlide(el) {
                if (isShortPlayerUrl()) return true;
                if (!el) return false;
                try {
                  var tag = (el.tagName || '').toUpperCase();
                  if (tag === 'YTM-REEL-VIDEO-RENDERER' || tag === 'YTD-REEL-VIDEO-RENDERER' ||
                      tag === 'REEL-VIDEO-IN-SEQUENCE-RENDERER') {
                    return true;
                  }
                  if (el.getAttribute && el.getAttribute('data-e2e') === 'recommend-list-item-container') {
                    return true;
                  }
                  var st = window.getComputedStyle(el);
                  if (st && st.scrollSnapAlign && st.scrollSnapAlign !== 'none') {
                    return true;
                  }
                } catch (e) {}
                return false;
              }

              function pauseElementMedia(el) {
                try {
                  var tag = (el.tagName || '').toUpperCase();
                  if (tag === 'VIDEO' || tag === 'AUDIO') {
                    el.pause();
                    el.muted = true;
                  }
                  var mediaNodes = el.querySelectorAll ? el.querySelectorAll('video, audio') : [];
                  for (var m = 0; m < mediaNodes.length; m++) {
                    mediaNodes[m].pause();
                    mediaNodes[m].muted = true;
                  }
                } catch (e) {}
              }

              function restorePost(el) {
                el.classList.remove('escudo-hidden-node');
                el.removeAttribute('data-escudo-short-skipped');
                if (el.dataset.escudoPrevDisplay !== undefined) {
                  el.style.display = el.dataset.escudoPrevDisplay;
                  delete el.dataset.escudoPrevDisplay;
                }
                el.style.removeProperty('visibility');
                el.style.removeProperty('opacity');
                el.style.removeProperty('pointer-events');
                el.style.removeProperty('height');
                el.style.removeProperty('min-height');
                el.style.removeProperty('margin');
                el.style.removeProperty('padding');
                var prev = el.previousElementSibling;
                if (prev && prev.classList.contains('escudo-placeholder')) prev.remove();
                delete el.dataset.antiAiBlocked;
                delete el.dataset.antiAiRevealed;
              }

              function restoreAllBlocked() {
                var nodes = document.querySelectorAll('[data-anti-ai-text-sig], [data-anti-ai-checked="true"], [data-anti-ai-blocked="true"], [data-escudo-short-skipped="1"]');
                for (var i = 0; i < nodes.length; i++) {
                  restorePost(nodes[i]);
                  nodes[i].removeAttribute('data-anti-ai-checked');
                  nodes[i].removeAttribute('data-anti-ai-text-sig');
                }
                var orphans = document.querySelectorAll('.escudo-placeholder');
                for (var k = 0; k < orphans.length; k++) orphans[k].remove();
                state.checkedImageUrls = {};
                state.checkedVideos = {};
                state.blockedShortKeys = {};
              }

              function applyBlock(el, verdict) {
                if (!el || el.dataset.antiAiRevealed === 'true') return;
                var isShort = isShortSnapSlide(el);
                if (!isShort && el.dataset.antiAiBlocked === 'true') return;
                injectStylesOnce();

                if (isShort) {
                  // NÃO marca antiAiBlocked nem oculta/pausa <video> em Shorts/Reels/TikTok pois o player recicla os mesmos elementos!
                  var currUrl = window.location.href || '';
                  if (state.lastSkippedUrl && currUrl === state.lastSkippedUrl) {
                    return;
                  }
                  var sk = getShortKey(el);
                  if (sk) state.blockedShortKeys[sk] = true;
                  if (verdict && verdict.autoSkip && state.config.enabled) {
                    var now = Date.now();
                    if (now > state.autoSkipCooldownUntil) {
                      state.lastSkippedUrl = currUrl;
                      state.autoSkipCooldownUntil = now + 2600;
                      postToApp({ type: 'AUTO_SKIP_SHORT' });
                    }
                  }
                } else {
                  el.dataset.antiAiBlocked = 'true';
                  if (state.config.hideCompletely || verdict.forceHide) {
                  pauseElementMedia(el);
                  el.dataset.escudoPrevDisplay = el.style.display || '';
                  el.style.setProperty('display', 'none', 'important');
                  el.style.setProperty('visibility', 'hidden', 'important');
                  el.style.setProperty('height', '0', 'important');
                  el.style.setProperty('min-height', '0', 'important');
                  el.style.setProperty('margin', '0', 'important');
                  el.style.setProperty('padding', '0', 'important');
                  el.classList.add('escudo-hidden-node');
                } else {
                  var isAd = verdict.rule === 'AD';
                  var placeholder = document.createElement('div');
                  placeholder.className = isAd ? 'escudo-placeholder escudo-placeholder-ad' : 'escudo-placeholder';
                  placeholder.setAttribute('role', 'button');

                  var left = document.createElement('div');
                  left.className = 'escudo-placeholder-left';

                  var icon = document.createElement('div');
                  icon.className = 'escudo-placeholder-icon';
                  icon.textContent = isAd ? '🚫' : '🛡️';

                  var textBox = document.createElement('div');
                  var title = document.createElement('div');
                  title.className = 'escudo-placeholder-title';
                  title.textContent = verdict.title || (isAd ? 'Anúncio / propaganda ocultada' : 'Conteúdo de IA ocultado');
                  var sub = document.createElement('div');
                  sub.className = 'escudo-placeholder-sub';
                  sub.textContent = 'Toque para revelar (' + verdict.reason + ')';
                  textBox.appendChild(title);
                  textBox.appendChild(sub);

                  left.appendChild(icon);
                  left.appendChild(textBox);

                  var badge = document.createElement('span');
                  badge.className = 'escudo-placeholder-tag';
                  badge.textContent = verdict.tag;

                  var actionsWrap = document.createElement('div');
                  actionsWrap.className = 'escudo-placeholder-actions';

                  if (!isAd) {
                    var notAiBtn = document.createElement('button');
                    notAiBtn.type = 'button';
                    notAiBtn.className = 'escudo-not-ai-btn';
                    notAiBtn.textContent = 'Não é IA';
                    notAiBtn.addEventListener('click', function(ev) {
                      ev.preventDefault();
                      ev.stopPropagation();
                      var meta = extractCardMetadata(el);
                      el.classList.remove('escudo-hidden-node');
                      el.style.display = el.dataset.escudoPrevDisplay || '';
                      el.dataset.antiAiRevealed = 'true';
                      placeholder.remove();
                      postToApp({
                        type: 'USER_MARK_REAL',
                        author: meta.author || '',
                        imageUrl: meta.imageUrl || '',
                        dataUrl: meta.dataUrl || ''
                      });
                    });
                    actionsWrap.appendChild(notAiBtn);
                  }
                  actionsWrap.appendChild(badge);

                  placeholder.appendChild(left);
                  placeholder.appendChild(actionsWrap);

                  el.dataset.escudoPrevDisplay = el.style.display || '';
                  el.style.setProperty('display', 'none', 'important');
                  el.classList.add('escudo-hidden-node');

                  placeholder.addEventListener('click', function(ev) {
                    ev.preventDefault();
                    ev.stopPropagation();
                    el.classList.remove('escudo-hidden-node');
                    el.style.display = el.dataset.escudoPrevDisplay || '';
                    el.dataset.antiAiRevealed = 'true';
                    placeholder.remove();
                  });

                  if (el.parentNode) {
                    el.parentNode.insertBefore(placeholder, el);
                  }
                  }
                }

                if (!verdict.skipCountPost) {
                  postToApp({
                    type: 'POST_BLOCKED',
                    count: 1,
                    rule: verdict.rule,
                    reason: verdict.reason
                  });
                }
              }

              function extractCardMetadata(el) {
                var meta = { author: '', imageUrl: '', dataUrl: '' };
                try {
                  var explicitAuthor = el.getAttribute && el.getAttribute('data-author');
                  if (explicitAuthor) {
                    meta.author = explicitAuthor.trim();
                  }
                  if (!meta.author) {
                    var isShortCtx = isShortPlayerUrl();
                    var scopeRoot = isShortCtx ? document : el;
                    var authorLinks = scopeRoot.querySelectorAll('a[href^="/"], a[href*="instagram.com/"], a[href*="x.com/"], a[href*="tiktok.com/@"], a[href*="youtube.com/@"], a[href*="/channel/"]');
                    var vh = window.innerHeight || 800;
                    for (var i = 0; i < Math.min(authorLinks.length, 30); i++) {
                      var aNode = authorLinks[i];
                      if (isShortCtx && aNode.getBoundingClientRect) {
                        var ar = aNode.getBoundingClientRect();
                        if (ar.height === 0 || ar.bottom < 0 || ar.top > vh) continue;
                      }
                      var href = aNode.getAttribute('href') || '';
                      var atMatch = href.match(/\/@([a-zA-Z0-9._-]{3,32})/);
                      if (atMatch && atMatch[1]) {
                        meta.author = atMatch[1];
                        break;
                      }
                      var pathMatch = href.match(/^\/([a-zA-Z0-9._-]{3,32})\/?$/);
                      if (pathMatch && pathMatch[1]) {
                        meta.author = pathMatch[1];
                        break;
                      }
                    }
                  }
                  var visual = findCandidateVisual(el);
                  if (visual) {
                    if (visual.type === 'dataUrl') meta.dataUrl = visual.value;
                    if (visual.type === 'url') meta.imageUrl = visual.value;
                  }
                  if (!meta.dataUrl) {
                    var liveVid = (el.querySelector && el.querySelector('video')) || (isShortPlayerUrl() ? document.querySelector('video') : null);
                    if (liveVid) {
                      var f = captureVideoFrameDataUrl(liveVid);
                      if (f) meta.dataUrl = f;
                    }
                  }
                } catch (e) {}
                return meta;
              }

              function findClosestPostCard(target) {
                if (!target) return null;
                var selectors = getSelectorsForHost();
                if (target.closest) {
                  for (var i = 0; i < selectors.length; i++) {
                    try {
                      var match = target.closest(selectors[i]);
                      if (match && match !== document.body && match !== document.documentElement) {
                        return match;
                      }
                    } catch (e) {}
                  }
                }
                // Fallback genérico para Reels/Shorts/TikTok fullscreen: sobe até achar container com <video> ou <img> grande
                var curr = target;
                for (var depth = 0; depth < 8 && curr && curr !== document.body; depth++) {
                  var tag = (curr.tagName || '').toUpperCase();
                  if (tag === 'ARTICLE' || (curr.querySelector && curr.querySelector('video'))) {
                    var r = curr.getBoundingClientRect ? curr.getBoundingClientRect() : null;
                    if (r && r.height >= 120 && r.height <= window.innerHeight * 1.4) {
                      return curr;
                    }
                  }
                  curr = curr.parentElement;
                }
                return null;
              }

              function findScrollableAncestor(el) {
                var curr = el && el.parentElement;
                while (curr && curr !== document.body && curr !== document.documentElement) {
                  try {
                    var st = window.getComputedStyle(curr);
                    var oy = st && st.overflowY;
                    if ((oy === 'auto' || oy === 'scroll' || oy === 'overlay') &&
                        curr.scrollHeight > curr.clientHeight + 40) {
                      return curr;
                    }
                  } catch (e) {}
                  curr = curr.parentElement;
                }
                return null;
              }

              function findNextUnblockedCard(fromEl) {
                var candidates = [];
                try {
                  var selectors = getSelectorsForHost();
                  var list = document.querySelectorAll(selectors.join(','));
                  for (var i = 0; i < list.length; i++) candidates.push(list[i]);
                } catch (e) {}

                if (candidates.length === 0) {
                  var vids = document.querySelectorAll('video');
                  for (var v = 0; v < vids.length; v++) {
                    var vc = findClosestPostCard(vids[v]) || vids[v];
                    if (candidates.indexOf(vc) === -1) candidates.push(vc);
                  }
                }

                for (var c = 0; c < candidates.length; c++) {
                  var node = candidates[c];
                  if (!node || node === fromEl) continue;
                  if (fromEl.compareDocumentPosition) {
                    var pos = fromEl.compareDocumentPosition(node);
                    // Aceita apenas elementos que vêm depois de fromEl no DOM
                    if (!(pos & 4)) continue;
                  }
                  if (node.contains && node.contains(fromEl)) continue;
                  if (fromEl.contains && fromEl.contains(node)) continue;
                  if (isBlockedOrInvalidCard(node)) continue;

                  // Avalia antecipadamente: se o próximo já for IA/AdSense/promoção paga, bloqueia e continua pulando
                  var verdict = evaluatePost(node);
                  if (verdict) {
                    applyBlock(node, verdict);
                    continue;
                  }

                  var hasVisual = node.querySelector && (node.querySelector('video') || node.querySelector('img'));
                  var textLen = (node.innerText || node.textContent || '').trim().length;
                  if (hasVisual || textLen >= 8 || node.offsetHeight > 40) {
                    return node;
                  }
                }
                return null;
              }

              function extractVideoTopics(el) {
                var stopWords = {
                  'para': 1, 'como': 1, 'mais': 1, 'esse': 1, 'essa': 1, 'isso': 1, 'aqui': 1, 'muito': 1,
                  'você': 1, 'voce': 1, 'tudo': 1, 'sobre': 1, 'quando': 1, 'depois': 1, 'antes': 1,
                  'video': 1, 'vídeo': 1, 'shorts': 1, 'short': 1, 'reels': 1, 'reel': 1, 'tiktok': 1,
                  'viral': 1, 'foryou': 1, 'paravoce': 1, 'explore': 1, 'trending': 1, 'parte': 1,
                  'follow': 1, 'curtir': 1, 'seguir': 1, 'with': 1, 'from': 1, 'that': 1, 'this': 1,
                  'have': 1, 'your': 1, 'what': 1, 'just': 1, 'like': 1, 'more': 1, 'when': 1, 'will': 1
                };
                var topics = [];
                var seen = {};
                function pushTopic(t) {
                  if (!t) return;
                  var c = t.toLowerCase().replace(/[^a-z0-9áàâãéêíóôõúç#_-]/gi, '').trim();
                  var bare = c.replace(/^#/, '');
                  if (bare.length < 4 || bare.length > 26 || stopWords[bare] || /^\d+$/.test(bare)) return;
                  if (seen[c]) return;
                  seen[c] = 1;
                  topics.push(c);
                }
                try {
                  var raw = (el.innerText || el.textContent || '');
                  var hashMatches = raw.match(/#[a-zA-Z0-9áàâãéêíóôõúç_]{3,24}/g) || [];
                  for (var h = 0; h < hashMatches.length && topics.length < 4; h++) {
                    pushTopic(hashMatches[h]);
                  }
                  if (topics.length < 2) {
                    var scope = isShortPlayerUrl() ? document : el;
                    var headingNodes = scope.querySelectorAll('h1, h2, h3, [data-e2e="browse-video-desc"], yt-formatted-string, .title, p');
                    var hText = '';
                    var vh = window.innerHeight || 800;
                    for (var n = 0; n < Math.min(headingNodes.length, 16); n++) {
                      var hn = headingNodes[n];
                      if (isShortPlayerUrl() && hn.getBoundingClientRect) {
                        var hr = hn.getBoundingClientRect();
                        if (hr.height === 0 || hr.bottom < 0 || hr.top > vh) continue;
                      }
                      var part = (hn.innerText || hn.textContent || '').trim();
                      if (part.length >= 6 && part.length <= 140) {
                        hText += ' ' + part;
                      }
                    }
                    var words = (hText || raw.slice(0, 160)).split(/\s+/);
                    for (var w = 0; w < words.length && topics.length < 3; w++) {
                      var clean = words[w].replace(/[^a-zA-Z0-9áàâãéêíóôõúç]/g, '');
                      if (clean.length >= 5) pushTopic(clean);
                    }
                  }
                } catch (e) {}
                return topics;
              }

              function advanceShortSlide(fromEl, scrollContainer, direction) {
                // Em feeds de Shorts/Reels/TikTok, o swipe nativo é executado em Kotlin via MotionEvent
                postToApp({ type: 'AUTO_SKIP_SHORT' });
              }

              function scrollToNextUnblocked(fromEl, scrollContainer) {
                var nextCard = findNextUnblockedCard(fromEl);
                if (nextCard && typeof nextCard.scrollIntoView === 'function') {
                  try {
                    nextCard.scrollIntoView({ behavior: 'smooth', block: 'start' });
                    return;
                  } catch (e) {
                    try { nextCard.scrollIntoView(true); return; } catch (e2) {}
                  }
                }
                var step = Math.round((window.innerHeight || 800) * 0.85);
                try {
                  if (scrollContainer && typeof scrollContainer.scrollBy === 'function') {
                    scrollContainer.scrollBy({ top: step, behavior: 'smooth' });
                  } else {
                    window.scrollBy({ top: step, behavior: 'smooth' });
                  }
                } catch (e) {
                  try { window.scrollBy(0, step); } catch (e2) {}
                }
              }

              function teachAndBlockElement(el) {
                if (!el) return false;
                var meta = extractCardMetadata(el);
                var scrollContainer = findScrollableAncestor(el);
                var isShort = isShortSnapSlide(el);

                if (isShort) {
                  var sk = getShortKey(el);
                  if (sk) state.blockedShortKeys[sk] = true;
                  state.lastSkippedUrl = window.location.href || '';
                  state.autoSkipCooldownUntil = Date.now() + 2600;
                  el.setAttribute('data-anti-ai-text-sig', 'user_ai_' + Date.now());
                  postToApp({
                    type: 'USER_MARK_AI',
                    author: meta.author || '',
                    imageUrl: meta.imageUrl || '',
                    dataUrl: meta.dataUrl || ''
                  });
                  return 'SWIPE_NEXT';
                }

                el.dataset.antiAiRevealed = '';
                delete el.dataset.antiAiRevealed;
                applyBlock(el, {
                  rule: 'ONNX',
                  tag: 'Ensinado IA',
                  title: 'Marcado como IA — removido',
                  reason: meta.author ? '@' + meta.author : 'Aprendizado local',
                  forceHide: true,
                  skipCountPost: true,
                  autoSkip: false
                });
                postToApp({
                  type: 'USER_MARK_AI',
                  author: meta.author || '',
                  imageUrl: meta.imageUrl || '',
                  dataUrl: meta.dataUrl || ''
                });

                setTimeout(function() {
                  scrollToNextUnblocked(el, scrollContainer);
                }, 90);
                return 'SCROLLED_FEED';
              }

              function dislikeAndSkipElement(el) {
                if (!el) return false;
                var meta = extractCardMetadata(el);
                var topics = extractVideoTopics(el);
                var scrollContainer = findScrollableAncestor(el);
                var isShort = isShortSnapSlide(el);

                if (isShort) {
                  var sk = getShortKey(el);
                  if (sk) state.blockedShortKeys[sk] = true;
                  state.lastSkippedUrl = window.location.href || '';
                  state.autoSkipCooldownUntil = Date.now() + 2600;
                  el.setAttribute('data-anti-ai-text-sig', 'user_dislike_' + Date.now());
                  postToApp({
                    type: 'USER_DISLIKE_TOPIC',
                    author: meta.author || '',
                    topics: topics
                  });
                  return 'SWIPE_NEXT';
                }

                el.dataset.antiAiRevealed = '';
                delete el.dataset.antiAiRevealed;
                applyBlock(el, {
                  rule: 'DISLIKE',
                  tag: 'Não Quero',
                  title: 'Tipo de vídeo ocultado',
                  reason: topics.length > 0 ? topics[0] : (meta.author ? '@' + meta.author : 'Preferência'),
                  forceHide: true,
                  skipCountPost: true,
                  autoSkip: false
                });
                postToApp({
                  type: 'USER_DISLIKE_TOPIC',
                  author: meta.author || '',
                  topics: topics
                });

                setTimeout(function() {
                  scrollToNextUnblocked(el, scrollContainer);
                }, 90);
                return 'SCROLLED_FEED';
              }

              function handleMarkClickCapture(ev) {
                if (!state.markModeActive) return;
                ev.preventDefault();
                ev.stopPropagation();
                if (typeof ev.stopImmediatePropagation === 'function') ev.stopImmediatePropagation();

                var card = findClosestPostCard(ev.target);
                exitMarkMode();
                if (card) {
                  teachAndBlockElement(card);
                } else {
                  postToApp({ type: 'USER_MARK_NOT_FOUND' });
                }
              }

              function enterMarkMode() {
                state.markModeActive = true;
                document.addEventListener('click', handleMarkClickCapture, true);
                postToApp({ type: 'USER_MARK_MODE', active: true });
              }

              function exitMarkMode() {
                state.markModeActive = false;
                document.removeEventListener('click', handleMarkClickCapture, true);
                if (state.markHoverEl && state.markHoverEl.classList) {
                  state.markHoverEl.classList.remove('escudo-mark-highlight');
                  state.markHoverEl = null;
                }
                postToApp({ type: 'USER_MARK_MODE', active: false });
              }

              function isBlockedOrInvalidCard(el) {
                if (!el || el === document.body || el === document.documentElement) return true;
                if (el.dataset && el.dataset.antiAiBlocked === 'true') return true;
                if (el.getAttribute && el.getAttribute('data-escudo-short-skipped') === '1') return true;
                if (el.classList && el.classList.contains('escudo-placeholder')) return true;
                if (el.closest && el.closest('[data-anti-ai-blocked="true"]')) return true;
                return false;
              }

              function findActiveVisibleCard() {
                var vh = window.innerHeight || 800;
                var vw = window.innerWidth || 400;
                var focusY = vh * 0.45;

                // 1. Prioriza vídeo ativo e mais centralizado no viewport (Reels, Shorts, TikTok)
                var bestCard = null;
                var bestScore = 0;
                var videos = document.querySelectorAll('video');
                for (var i = 0; i < videos.length; i++) {
                  var v = videos[i];
                  if (isBlockedOrInvalidCard(v)) continue;
                  var rect = v.getBoundingClientRect();
                  var visibleTop = Math.max(0, rect.top);
                  var visibleBottom = Math.min(vh, rect.bottom);
                  var visibleH = Math.max(0, visibleBottom - visibleTop);
                  if (visibleH < 60) continue;
                  var centerY = rect.top + rect.height * 0.5;
                  var distPenalty = Math.max(0.25, 1.0 - Math.abs(centerY - focusY) / vh);
                  var area = visibleH * Math.max(0, rect.width);
                  var playingBonus = (!v.paused && !v.ended) ? 1.8 : 1.0;
                  var score = area * playingBonus * distPenalty;
                  if (score > bestScore) {
                    var candidate = findClosestPostCard(v) || v.parentElement || v;
                    if (!isBlockedOrInvalidCard(candidate)) {
                      bestScore = score;
                      bestCard = candidate;
                    }
                  }
                }
                if (bestCard) return bestCard;

                // 2. Fallback: elemento no centro da tela
                try {
                  var centerEl = document.elementFromPoint(vw * 0.5, focusY);
                  var centerCard = findClosestPostCard(centerEl);
                  if (centerCard && !isBlockedOrInvalidCard(centerCard)) {
                    return centerCard;
                  }
                } catch (e) {}

                // 3. Fallback: card visível mais próximo do centro
                var selectors = getSelectorsForHost();
                var cards = [];
                try {
                  cards = document.querySelectorAll(selectors.join(','));
                } catch (e) {}
                var bestDist = Infinity;
                var closestCard = null;
                for (var c = 0; c < cards.length; c++) {
                  var card = cards[c];
                  if (isBlockedOrInvalidCard(card)) continue;
                  var cr = card.getBoundingClientRect();
                  if (cr.height < 60 || cr.bottom < 0 || cr.top > vh) continue;
                  var cCenterY = cr.top + cr.height * 0.5;
                  var dist = Math.abs(cCenterY - focusY);
                  if (dist < bestDist) {
                    bestDist = dist;
                    closestCard = card;
                  }
                }
                return closestCard;
              }

              function markVisibleVideoAsAi() {
                var target = findActiveVisibleCard();
                return target ? teachAndBlockElement(target) : false;
              }

              function dislikeVisibleVideo() {
                var target = findActiveVisibleCard();
                return target ? dislikeAndSkipElement(target) : false;
              }

              // Função global chamada pelo Kotlin quando o modelo ONNX detecta imagem de IA
              window.__aiShieldBlockPost = function(postId, confidence) {
                var el = state.postRegistry[postId] || document.querySelector('[data-ai-shield-id="' + postId + '"]');
                if (!el || !state.config.enabled) return;
                var pct = Math.round((Number(confidence) || 0.9) * 100);
                applyBlock(el, {
                  rule: 'ONNX',
                  tag: 'ONNX ' + pct + '%',
                  title: 'Conteúdo de IA bloqueado (' + pct + '%)',
                  reason: 'IA visual local ' + pct + '%'
                });
              };

               function ensureIntersectionObserver() {
                if (state.intersectionObserver || typeof IntersectionObserver !== 'function') return;
                state.intersectionObserver = new IntersectionObserver(function(entries) {
                  for (var i = 0; i < entries.length; i++) {
                    var entry = entries[i];
                    var el = entry.target;
                    var postId = el.getAttribute('data-ai-shield-id');
                    if (!postId) continue;

                    // Pré-avaliação e pré-bloqueio de itens antes de aparecerem completamente na tela
                    if (entry.isIntersecting && state.config.enabled) {
                      var verdict = evaluatePost(el);
                      if (verdict) {
                        verdict.autoSkip = isShortSnapSlide(el);
                        applyBlock(el, verdict);
                        continue;
                      }
                    }

                    if (entry.isIntersecting && state.config.enabled && state.config.localAiEnabled) {
                      if (state.dwellTimers[postId] || el.dataset.antiAiBlocked === 'true') continue;
                      state.dwellTimers[postId] = setTimeout((function(node, id) {
                        return function() {
                          delete state.dwellTimers[id];
                          if (!state.config.enabled || !state.config.localAiEnabled) return;
                          if (node.dataset.antiAiBlocked === 'true') return;
                          var visual = findCandidateVisual(node);
                          if (!visual) return;
                          if (visual.type === 'url') {
                            if (state.checkedImageUrls[visual.value]) return;
                            state.checkedImageUrls[visual.value] = true;
                            postToApp({
                              type: 'CHECK_IMAGE',
                              postId: id,
                              imageUrl: visual.value
                            });
                          } else if (visual.type === 'dataUrl') {
                            postToApp({
                              type: 'CHECK_IMAGE_DATA',
                              postId: id,
                              dataUrl: visual.value
                            });
                          }
                        };
                      })(el, postId), 250);
                    } else if (state.dwellTimers[postId]) {
                      clearTimeout(state.dwellTimers[postId]);
                      delete state.dwellTimers[postId];
                    }
                  }
                }, { rootMargin: '280px 0px 280px 0px', threshold: [0.0, 0.15, 0.5] });
              }

              function registerForVisualCheck(el) {
                if (!state.config.localAiEnabled) return;
                var postId = el.getAttribute('data-ai-shield-id');
                if (!postId) {
                  state.postCounter++;
                  postId = 'post_' + state.postCounter;
                  el.setAttribute('data-ai-shield-id', postId);
                }
                state.postRegistry[postId] = el;
                ensureIntersectionObserver();
                if (state.intersectionObserver) {
                  state.intersectionObserver.observe(el);
                }
              }

              function reportScanStatus(scannedCount, blockedCount) {
                var sig = scannedCount + ':' + blockedCount;
                if (sig === state.lastStatusSig) return;
                state.lastStatusSig = sig;
                postToApp({
                  type: 'SCAN_STATUS',
                  scanned: scannedCount,
                  blocked: blockedCount
                });
              }

              function scanFeed(forceReset) {
                syncAdBlockAttribute();
                hideAppInstallBanners();
                detectAndPostThemeColor();
                if (!state.config.enabled) {
                  reportScanStatus(0, 0);
                  return;
                }
                trySkipYouTubeAd();

                if (forceReset) {
                  var oldNodes = document.querySelectorAll('[data-anti-ai-text-sig]');
                  for (var r = 0; r < oldNodes.length; r++) {
                    if (oldNodes[r].dataset.antiAiBlocked !== 'true') {
                      oldNodes[r].removeAttribute('data-anti-ai-text-sig');
                    }
                  }
                }

                var selectors = getSelectorsForHost();
                var candidates;
                try {
                  candidates = document.querySelectorAll(selectors.join(','));
                } catch (err) {
                  return;
                }

                var scannedCount = 0;
                var blockedCount = document.querySelectorAll('[data-anti-ai-blocked="true"]').length;

                for (var i = 0; i < candidates.length; i++) {
                  var el = candidates[i];
                  if (!el) continue;
                  if (el.classList && el.classList.contains('escudo-placeholder')) continue;
                  if (el.dataset.antiAiBlocked === 'true' || el.dataset.antiAiRevealed === 'true') {
                    scannedCount++;
                    continue;
                  }
                  if (el.closest && el.closest('[data-anti-ai-blocked="true"]')) continue;

                  // Usa assinatura de tamanho (texto + imagens + vídeos) para reavaliar skeletons após renderização SPA
                  var rawTxt = (el.innerText || el.textContent || '');
                  var imgCount = el.querySelectorAll ? el.querySelectorAll('img').length : 0;
                  var videoCount = el.querySelectorAll ? el.querySelectorAll('video').length : 0;
                  var sig = rawTxt.length + ':' + imgCount + ':' + videoCount;
                  if (rawTxt.length < 4 && imgCount === 0 && videoCount === 0) continue;

                  scannedCount++;
                  if (el.getAttribute('data-anti-ai-text-sig') === sig) continue;
                  el.setAttribute('data-anti-ai-text-sig', sig);

                  // Reaplica skip caso o SPA tenha reciclado o mesmo Short/Reel já marcado
                  var shortKey = isShortSnapSlide(el) ? getShortKey(el) : '';
                  if (shortKey && state.blockedShortKeys[shortKey]) {
                    applyBlock(el, { rule: 'ONNX', tag: 'Pulado', reason: 'Já bloqueado', skipCountPost: true, autoSkip: true });
                    blockedCount++;
                    continue;
                  }

                  var verdict = evaluatePost(el);
                  if (verdict) {
                    verdict.autoSkip = isShortSnapSlide(el);
                    applyBlock(el, verdict);
                    blockedCount++;
                  } else if (state.config.localAiEnabled) {
                    registerForVisualCheck(el);
                  }
                }

                reportScanStatus(scannedCount, blockedCount);
              }

              function scheduleScan() {
                if (state.debounceTimer) clearTimeout(state.debounceTimer);
                state.debounceTimer = setTimeout(function() { scanFeed(false); }, 180);
              }

              function hookSpaAndScroll() {
                if (state.spaHooked) return;
                state.spaHooked = true;
                window.addEventListener('scroll', function(ev) {
                  try {
                    var target = ev && ev.target;
                    var currY = (target && typeof target.scrollTop === 'number')
                      ? target.scrollTop
                      : (window.scrollY || window.pageYOffset || 0);
                    if (currY > state.lastScrollY + 4) state.scrollDir = 1;
                    else if (currY < state.lastScrollY - 4) state.scrollDir = -1;
                    state.lastScrollY = currY;
                  } catch (e) {}
                  scheduleScan();
                }, { passive: true, capture: true });
                window.addEventListener('popstate', scheduleScan);
                window.addEventListener('DOMContentLoaded', function() {
                  startObserver();
                  scheduleScan();
                });
                try {
                  var origPush = history.pushState;
                  history.pushState = function() {
                    var res = origPush.apply(this, arguments);
                    setTimeout(function() { scanFeed(false); }, 400);
                    return res;
                  };
                  var origReplace = history.replaceState;
                  history.replaceState = function() {
                    var res = origReplace.apply(this, arguments);
                    setTimeout(function() { scanFeed(false); }, 400);
                    return res;
                  };
                } catch (e) {}

                if (!state.intervalTimer) {
                  state.intervalTimer = setInterval(function() {
                    if (!document.hidden && state.config.enabled) {
                      trySkipYouTubeAd();
                      scanFeed(false);
                    }
                  }, 1500);
                }
              }

              function startObserver() {
                if (state.observer) return;
                var root = document.body || document.documentElement;
                if (!root) return;
                state.observer = new MutationObserver(function(mutations) {
                  for (var i = 0; i < mutations.length; i++) {
                    if ((mutations[i].addedNodes && mutations[i].addedNodes.length > 0) ||
                        mutations[i].type === 'characterData') {
                      scheduleScan();
                      break;
                    }
                  }
                });
                state.observer.observe(root, { childList: true, subtree: true, characterData: true });
              }

              window.__ESCUDO_ANTI_IA__ = {
                updateConfig: function(nextConfig) {
                  var prev = state.config || {};
                  state.config = nextConfig;
                  syncAdBlockAttribute();
                  if (!nextConfig.enabled) {
                    restoreAllBlocked();
                    hideAppInstallBanners();
                    detectAndPostThemeColor();
                    reportScanStatus(0, 0);
                    return;
                  }
                  var prevBl = Array.isArray(prev.blacklist) ? prev.blacklist : [];
                  var nextBl = Array.isArray(nextConfig.blacklist) ? nextConfig.blacklist : [];
                  var prevDt = Array.isArray(prev.dislikedTopics) ? prev.dislikedTopics : [];
                  var nextDt = Array.isArray(nextConfig.dislikedTopics) ? nextConfig.dislikedTopics : [];
                  var relaxedRules =
                    prev.enabled !== nextConfig.enabled ||
                    prev.hideCompletely !== nextConfig.hideCompletely ||
                    (prev.useBlacklist && !nextConfig.useBlacklist) ||
                    (prev.blockAdsEnabled && !nextConfig.blockAdsEnabled) ||
                    (prev.localAiEnabled && !nextConfig.localAiEnabled) ||
                    nextBl.length < prevBl.length ||
                    nextDt.length < prevDt.length;

                  if (relaxedRules) {
                    restoreAllBlocked();
                  }
                  startObserver();
                  hookSpaAndScroll();
                  if (relaxedRules) {
                    scheduleScan();
                  } else {
                    scanFeed(true);
                  }
                },
                rescan: scanFeed,
                hideAppInstallBanners: hideAppInstallBanners,
                detectAndPostThemeColor: detectAndPostThemeColor,
                enterMarkMode: enterMarkMode,
                exitMarkMode: exitMarkMode,
                markVisibleVideoAsAi: markVisibleVideoAsAi,
                dislikeVisibleVideo: dislikeVisibleVideo,
                resumeActiveVideoIfNeeded: function() {
                  if (!isShortPlayerUrl()) return;
                  try {
                    var vids = document.querySelectorAll('video');
                    var vh = window.innerHeight || 800;
                    for (var i = 0; i < vids.length; i++) {
                      var v = vids[i];
                      var r = v.getBoundingClientRect();
                      if (r.height >= 120 && r.bottom > vh * 0.25 && r.top < vh * 0.75) {
                        if (v.paused && !v.ended) {
                          v.muted = false;
                          var p = v.play();
                          if (p && p.catch) p.catch(function(){});
                        }
                        break;
                      }
                    }
                  } catch (e) {}
                },
                recoverStuckShort: function() {
                  if (!isShortPlayerUrl()) return 'OK';
                  try {
                    var curr = window.location.href || '';
                    if (state.lastSkippedUrl && curr === state.lastSkippedUrl) {
                      return 'NEEDS_REFRESH';
                    }
                    var vids = document.querySelectorAll('video');
                    var vh = window.innerHeight || 800;
                    for (var i = 0; i < vids.length; i++) {
                      var v = vids[i];
                      var r = v.getBoundingClientRect();
                      if (r.height >= 120 && r.bottom > vh * 0.25 && r.top < vh * 0.75) {
                        if (v.error || v.networkState === 3) {
                          return 'NEEDS_REFRESH';
                        }
                        if (v.paused && !v.ended) {
                          v.muted = false;
                          var p = v.play();
                          if (p && p.catch) p.catch(function(){});
                        }
                        break;
                      }
                    }
                  } catch (e) {}
                  return 'OK';
                }
              };

              injectStylesOnce();
              syncAdBlockAttribute();
              hideAppInstallBanners();
              detectAndPostThemeColor();
              startObserver();
              hookSpaAndScroll();
              if (state.config.enabled) {
                scanFeed(false);
              }
            })();
        """.trimIndent()
    }
}
