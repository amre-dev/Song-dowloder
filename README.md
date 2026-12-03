<div align="center">

# 🎵 Amrtune

**تنزيل الصوت والفيديو على أندرويد، بواجهة عربية بسيطة**

بدون إعلانات · بدون حساب خاص بالتطبيق · ما بيجمع بياناتك

[![Build](../../actions/workflows/build.yml/badge.svg)](../../actions/workflows/build.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-34D3B0.svg)](LICENSE)
![Android](https://img.shields.io/badge/Android-10%2B-34D3B0)

### [⬇️ تنزيل آخر نسخة](../../releases/tag/latest)

</div>

## ✨ الميزات

| | |
|---|---|
| 🔍 **البحث** | بحث بيوتيوب عن فيديوهات وقوائم تشغيل من داخل التطبيق |
| 🔗 **الروابط** | لصق رابط، أو مشاركته للتطبيق مباشرة |
| 🎧 **الصيغ** | m4a (بدون تحويل) · mp3 · mp4 بدقات متعددة |
| 📃 **قوائم التشغيل** | تحديد المقاطع وتنزيلها دفعة واحدة |
| ⏬ **التنزيلات** | طابور، تنزيلات متزامنة، إعادة المحاولة، خيار واي فاي فقط |
| 🏷️ **الوسوم** | العنوان والفنان وصورة الغلاف داخل الملف |
| ♻️ **منع التكرار** | تنبيه إذا المقطع منزّل من قبل |
| 🌐 **مواقع التواصل** | إنستغرام وفيسبوك و X وغيرها عبر yt-dlp، مع تسجيل دخول عند الحاجة |

## 📱 المتطلبات

- أندرويد 10 أو أحدث
- معالج `arm64-v8a` (أغلب الموبايلات الحديثة)

## 📂 مكان الحفظ

| النوع | المجلد |
|---|---|
| الصوت | `Music/SongsDownloader` |
| الفيديو | `Movies/SongsDownloader` |

الأغاني المنزّلة بتظهر بأي مشغّل، ومنها [AmrPlayer](https://github.com/amre-dev/music_player).

## 🔒 الخصوصية

كل شي بيصير على جهازك. إذا سجّلت دخولك لموقع تواصل، جلسة الدخول (مو كلمة السر) بتنحفظ مشفّرة على الجهاز وبتقدر تحذفها من الإعدادات.

## 🧱 التقنية

Kotlin · Jetpack Compose · NewPipe Extractor · yt-dlp · FFmpeg · LAME (C/JNI) · OkHttp

```
app/src/main/
├── cpp/                         جسر LAME لتشفير MP3
└── java/com/spiderstudio/songs/
    ├── MainActivity.kt · Ui.kt          الواجهة
    ├── Search.kt · Playlist.kt          البحث وقوائم التشغيل
    ├── Engine.kt · Ytdlp.kt             محركات التنزيل
    ├── Queue.kt · DownloadService.kt    الطابور والخدمة
    ├── Mp3.kt · Mp4Tagger.kt            التحويل والوسوم
    └── LoginActivity.kt · Cookies.kt    تسجيل الدخول
```

## 🛠️ البناء

تلقائي عبر GitHub Actions مع كل رفع على `main`، والملف `SongsDownloader.apk` بينتشر بصفحة Releases.
ممكن ترفع ملف `project.zip` على جذر المستودع والـ workflow بيفكّه لحاله. مصدر LAME بينزل تلقائياً وقت البناء.

> `app/debug.keystore` مفتاح تجريبي ثابت للتحديث فوق النسخ السابقة، ومو مناسب للنشر الرسمي.

## ⚠️ استعمال مسؤول

التطبيق غير تابع لـ YouTube أو Google. نزّل فقط المحتوى المسموح لك بتنزيله، والتزم بحقوق النشر وشروط استخدام المواقع.

## 📄 الترخيص

[GPL-3.0](LICENSE) · تراخيص المكتبات بملف [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

---

<div align="center">Spider Studio 🕷️</div>
