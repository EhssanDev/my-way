# Google Play listing – Tab Remote

Package: `dev.ehssan.tabremote` (permanent once uploaded)
Privacy policy URL: https://ehssandev.github.io/my-way/privacy.html  (enable GitHub Pages: Settings → Pages → main → /docs)

## English
**Title (30):** Tab Remote – Tablet Remote
**Short description (80):** Control your tablet from your phone: mouse, volume, typing and screen view.
**Full description:**
Tab Remote turns your phone into a remote control for your Android tablet over your own Wi-Fi. No account, no cloud, no ads.

• Touchpad mouse – move, tap, drag, two-finger scroll, two-finger tap for back
• Volume, mute, media keys and screen brightness
• Type on your phone, text appears on the tablet
• Launch any tablet app from a searchable list
• Optional live view of the tablet screen that you can control by touch
• System buttons: back, home, recents, notifications, quick settings, screenshot, lock
• Pair once with a 6-digit code, then reconnect automatically
• Works entirely on your local network – nothing leaves your Wi-Fi

How to use: install on both devices, choose Tablet on one and Phone on the other, enable the accessibility service on the tablet, then pair with the code. The accessibility service is used only to perform the actions you send from your phone; the app does not read or store your screen content.

## العربية
**العنوان:** Tab Remote – ريموت التابلت
**وصف قصير:** تحكّم بتابلتك من جوالك: ماوس وصوت وكتابة وعرض الشاشة.
**الوصف الكامل:**
يحوّل Tab Remote جوالك إلى ريموت لتابلت أندرويد عبر شبكة الواي فاي لديك. بدون حساب وبدون سحابة وبدون إعلانات.

• ماوس لمسي: تحريك ونقر وسحب وتمرير بإصبعين ورجوع بنقرة إصبعين
• الصوت والكتم والوسائط وسطوع الشاشة
• اكتب على جوالك فيظهر النص في التابلت
• افتح أي تطبيق في التابلت من قائمة قابلة للبحث
• عرض مباشر اختياري لشاشة التابلت مع التحكم باللمس
• أزرار النظام: رجوع والرئيسية والأخيرة والإشعارات والإعدادات السريعة ولقطة الشاشة والقفل
• اقتران مرة واحدة برمز من 6 أرقام ثم اتصال تلقائي
• يعمل كلياً داخل شبكتك المحلية ولا يخرج شيء منها

طريقة الاستخدام: ثبّت التطبيق على الجهازين، اختر «التابلت» على أحدهما و«الجوال» على الآخر، فعّل خدمة إمكانية الوصول على التابلت ثم اقترن بالرمز. تُستخدم الخدمة لتنفيذ ما ترسله من جوالك فقط، ولا يقرأ التطبيق محتوى شاشتك ولا يخزّنه.

## Assets (in this folder)
- icon-512.png, feature-graphic-1024x500.png
- Screenshots: take 2–8 phone screenshots (Remote/mouse, Controls, Apps, Screen view) and 2+ tablet screenshots (Tablet pairing screen).

## Play Console answers
**Category:** Tools. **Contains ads:** No. **Target audience:** 18+ (not for children).
**Content rating questionnaire:** no violence, no user-generated content, no data sharing → Everyone.

**Data safety:** Data collected: none. Data shared: none. Encryption in transit: pairing secret is never sent in clear (HMAC challenge); traffic stays on local network. Users can delete data: yes (uninstall / remove paired device).

**Accessibility API declaration (not an accessibility tool – do NOT set isAccessibilityTool):**
- Core feature: remote control of the user's own tablet from the user's own phone.
- Why the API is needed: perform taps/swipes (dispatchGesture), system actions (performGlobalAction: back, home, recents, notifications, lock, screenshot) and set text in the focused input field. There is no other public API that lets one app perform these actions on the device.
- Data: the app does not collect, store or share content from the screen. It reads only the focused text field to append typed text.
- All actions are triggered by explicit user commands from a paired phone; nothing is autonomous.
- In-app prominent disclosure with explicit consent is shown before the user is sent to enable the service.

**Foreground service declaration – mediaProjection:** the optional "screen view" feature streams the tablet screen to the user's paired phone. It starts only after the user approves the system screen-capture prompt and turns it on from the phone, shows a persistent notification, and stops when disabled. Record a short screen video: tablet → "Allow screen sharing" → system prompt → phone → "Show tablet screen" → touch control → stop.

**Permissions to justify:** WRITE_SETTINGS (optional brightness control), POST_NOTIFICATIONS (foreground service notice), queries LAUNCHER (list/launch tablet apps).

## Release steps
1. Repo → Settings → Secrets and variables → Actions → add `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (values from the files you were sent). Keep a private backup of upload.jks.
2. Push (or run the workflow) → download artifact `tabremote-release-aab`.
3. Play Console → Create app → Production/Closed testing → upload the .aab, enrol in Play App Signing.
4. Fill store listing, Data safety, Accessibility + Foreground service declarations, content rating.
5. New personal developer accounts must run a closed test with 12+ testers for 14 days before production.
