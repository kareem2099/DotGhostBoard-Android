# Google Play Store Listing — DotGhostBoard (Offline)

Ready-to-paste metadata for Google Play Console (**English — en-US** and **Arabic — ar**).
Store graphics are in [`docs/play-assets/`](play-assets/):
- App icon (`512×512` PNG): [`docs/play-assets/play-icon-512.png`](play-assets/play-icon-512.png)
- Feature graphic (`1024×500` PNG): [`docs/play-assets/play-feature-1024x500.png`](play-assets/play-feature-1024x500.png)
- Phone screenshots: [`docs/assets/`](assets/)

---

## English (`en-US`)

### App name *(max 30 chars)*
```
DotGhostBoard: Private Vault
```
*(28 characters)*

### Short description *(max 80 chars)*
```
100% offline encrypted clipboard history, secret Vault, and privacy keyboard.
```
*(77 characters)*

### Full description *(max 4,000 chars)*
```
DotGhostBoard keeps what you copy — and the passwords, API tokens, keys, and notes you choose to save — inside an encrypted store directly on your phone.

No accounts. No cloud servers. No analytics. No ads.
The Offline build requests zero network permissions, so your data physically cannot leave your device.

━━━ KEY FEATURES ━━━

📋 ENCRYPTED CLIPBOARD HISTORY
• Save copied text encrypted at rest with SQLCipher.
• Pin important clips, search instantly, and filter by automatic tags (#link, #email, #ip, #path, #hash, #json, #code).
• Move any clip straight into your Vault in one tap.
• Automatic secret detection keeps passwords and tokens out of plain history and asks before saving to the Vault.
• Configurable retention limits with database compaction when cleared.

🔐 ON-DEVICE SECRET VAULT
• Organize Passwords, API Tokens, Private Keys, Secure Notes, and Generic secrets.
• Every Vault record is individually encrypted with AES-256-GCM bound to its record ID.
• Keeps the last 3 previous values for each secret.
• Built-in strong password generator with length controls, character groups, and a live strength meter.
• Optional expiry dates and 24-hour expiration reminders for API tokens.
• Import 2FA backup codes from .txt files with review before saving.
• Export and import encrypted .vault backups compatible with DotGhostBoard for Linux.

⌨️ OPTIONAL PRIVACY KEYBOARD
• Clean English and Arabic layouts, symbols, numbers, and a developer keys page (Esc, Tab, arrows, Home, End).
• Paste recent clips directly from the top strip, or search and insert Vault secrets straight into fields without touching the system clipboard.
• One-tap password generation inside password fields.
• Opt-in password save offers — nothing is ever saved without your confirmation.
• Zero dictionary learning, zero keystroke logging, stealth key feedback in private fields, and shuffled PIN pads.

📥 CAPTURE WITHOUT SWITCHING KEYBOARDS
• Use Android Share from any app, the Save Clipboard Quick Settings tile, or simply open DotGhostBoard.
• Copies made while locked are sealed to a public key (X25519) and decrypted only after your next unlock.

🔒 BUILT FOR SECURITY
• Master password (Argon2id, 64 MiB) + optional strong biometric unlock backed by Android Keystore.
• Paper Recovery Kit restores access if you forget your password.
• Auto-locks on screen off, idle timeout, and background switch.
• Blocks screenshots, screen recording, and recents previews.
• Full English and Arabic (RTL) interface.

Part of DotSuite — private, lightweight productivity tools.
Learn more: https://dotsuite.dev/en/product/dotghostboard-android
```

### Release notes — `1.0.0-beta01` (`en-US`, max 500 chars)
```
First beta of DotGhostBoard Offline for Android:
• Refreshed Ghost Dark UI with custom vector icons across History, Vault, Settings, Lock, and Reminders.
• Improved password strength meter, keyboard Done/Next actions, and instant copy feedback.
• Fixed Android 13+ themed icon, Quick Settings tile icon, dark status bar contrast, and keyboard offer strip.
• 100% offline, SQLCipher + AES-256-GCM encryption, and full English & Arabic RTL.
```

---

## العربية (`ar`)

### اسم التطبيق *(بحد أقصى 30 حرفًا)*
```
DotGhostBoard: خزنة وحافظة
```
*(26 حرفًا)*

### الوصف المختصر *(بحد أقصى 80 حرفًا)*
```
سجل حافظة مشفر، خزنة أسرار، وكيبورد خصوصية يعمل 100% بدون إنترنت.
```
*(65 حرفًا)*

### الوصف الكامل *(بحد أقصى 4000 حرف)*
```
يحفظ DotGhostBoard ما تنسخه — بالإضافة إلى كلمات المرور وتوكنات الـ API والمفاتيح والملاحظات التي تختار حفظها — داخل مخزن مشفّر بالكامل على هاتفك فقط.

بدون حسابات. بدون خوادم سحابية. بدون تحليلات أو تتبع. بدون إعلانات.
نسخة الأوفلاين لا تطلب صلاحية الإنترنت إطلاقًا، لذلك لا يمكن لبياناتك مغادرة جهازك.

━━━ أبرز المميزات ━━━

📋 سجل حافظة مشفّر
• تخزين النصوص المنسوخة بشكل مشفّر محليًا باستخدام SQLCipher.
• تثبيت العناصر المهمة، بحث فوري، ووسوم تلقائية (#link، #email، #ip، #path، #hash، #json، #code).
• نقل أي عنصر من السجل إلى الخزنة بضغطة واحدة.
• كاشف أسرار تلقائي يمنع دخول كلمات المرور والتوكنات إلى السجل العادي ويسألك قبل حفظها في الخزنة.
• تحكّم في عدد العناصر المحفوظة مع ضغط قاعدة البيانات عند المسح.

🔐 خزنة أسرار محلية
• تنظيم كلمات المرور، رموز API، المفاتيح الخاصة، الملاحظات الآمنة، والأسرار العامة.
• تشفير كل عنصر في الخزنة بشكل مستقل باستخدام AES-256-GCM.
• الاحتفاظ بآخر 3 قيم سابقة لكل سر مع إمكانية مراجعتها أو نسخها.
• مولّد كلمات مرور قوية مع تحكم في الطول ومجموعات الأحرف ومقياس قوة فوري.
• تواريخ انتهاء وتنبيهات قبل 24 ساعة من انتهاء صلاحية التوكنات (ومسح QR تذكيرات اللاب من نسخة لينكس).
• استيراد أكواد استرداد 2FA من ملفات .txt مع المراجعة قبل الحفظ.
• نسخ احتياطية مشفّرة بصيغة .vault متوافقة مع DotGhostBoard لنظام لينكس.

⌨️ كيبورد خصوصية اختياري
• تخطيطات عربية وإنجليزية، أرقام، رموز، وصفحة مفاتيح للمطورين (Esc، Tab، الأسهم، Home، End).
• لصق أحدث النصوص المنسوخة مباشرة من الشريط العلوي، أو البحث في الخزنة وإدخال السر مباشرة في الحقل دون لمس الحافظة.
• توليد كلمة مرور قوية وحفظها في الخزنة بضغطة واحدة داخل حقول كلمات المرور.
• اقتراح حفظ كلمات المرور (اختياري) — لا يُحفظ شيء أبدًا إلا بموافقتك.
• بدون قاموس، بدون تعلم كلمات، بدون تسجيل ضغطات، ولوحة أرقام عشوائية لحقول الـ PIN.

📥 التقاط النسخ بدون تغيير الكيبورد
• عبر المشاركة (Share) من أي تطبيق، أو زر الإعدادات السريعة (Quick Settings)، أو عند فتح التطبيق.
• النصوص المنسوخة أثناء القفل تُختم بمفتاح عام (X25519) وتظهر فقط بعد فتح القفل.

🔒 أمان وخصوصية بدون تنازلات
• كلمة مرور رئيسية (Argon2id بذاكرة 64 MiB) + فتح اختياري بالبصمة عبر Android Keystore.
• مفتاح استرداد ورقي (Recovery Kit) لاستعادة الوصول عند نسيان كلمة المرور.
• قفل تلقائي عند إطفاء الشاشة أو الخمول أو الانتقال للخلفية.
• منع لقطات الشاشة وتسجيل الشاشة ومعاينة التطبيقات الأخيرة.
• واجهة كاملة بالعربية (RTL) والإنجليزية.

جزء من مجموعة DotSuite للأدوات الخفيفة التي تحترم الخصوصية.
المزيد: https://dotsuite.dev/en/product/dotghostboard-android
```

### ملاحظات الإصدار — `1.0.0-beta01` (`ar`, max 500 chars)
```
أول إصدار تجريبي (Beta) من DotGhostBoard Offline لأندرويد:
• تحديث شامل لواجهة Ghost Dark بأيقونات Vector نظيفة في السجل والخزنة والإعدادات والقفل والتنبيهات.
• تحسين مقياس قوة كلمة المرور، أزرار الكيبورد السريعة، وتنبيه النسخ الفوري.
• إصلاح أيقونة أندرويد 13+ أحادية اللون، أيقونة الإعدادات السريعة، تباين شريط الحالة، وتنسيق شريط اقتراح حفظ الباسورد في الكيبورد.
• يعمل 100% أوفلاين بدون صلاحية إنترنت، بتشفير SQLCipher و AES-256-GCM ودعم كامل للعربية.
```

---

## Play Console Pre-Submission Checklist

1. **App bundle**: Upload `app/build/outputs/bundle/offlineRelease/app-offline-release.aab` (`versionCode = 2`, `versionName = 1.0.0-beta01`).
2. **Track**: Start with **Closed testing** (requires 12 opted-in testers for 14 days on personal developer accounts before Production access) or **Internal testing** first to verify on physical phones.
3. **Category & Tags**: `Productivity` (or `Tools`) · Tags: `Clipboard`, `Password manager`, `Privacy`, `Keyboard`.
4. **Contact details**: `support@dotsuite.dev` · Website: `https://dotsuite.dev/en/product/dotghostboard-android`.
5. **Privacy Policy**: `https://dotsuite.dev/en/dotghostboard/privacy` (verify it loads HTTP 200 in an incognito browser before submitting).
6. **Data Safety**:
   - Does your app collect or share any of the required user data types? → **No**.
   - Offline APK has zero network permissions (`INTERNET` / `ACCESS_NETWORK_STATE` absent).
7. **Permissions justification (if Play Console prompts)**:
   - `CAMERA`: Optional, requested at runtime only when scanning a laptop token-expiry reminder QR code from DotGhostBoard for Linux; frames are decoded in memory and never stored.
   - `POST_NOTIFICATIONS`: Optional, used for local token expiry reminders and opt-in password save offers when the keyboard closes (notifications never include secrets).
   - `RECEIVE_BOOT_COMPLETED`: Reschedules local AlarmManager token expiry reminders after device restart.
8. **App Access**: All functionality is accessible without external accounts/credentials — paste the reviewer walkthrough from [`docs/play-offline-release.md`](play-offline-release.md).
9. **Content Rating**: IARC questionnaire → **Everyone / PEGI 3** (no UGC, no internet sharing, no ads, no in-app purchases).
10. **Target Audience**: 18+ (developer / privacy utility; avoids Families policy extra review overhead).
