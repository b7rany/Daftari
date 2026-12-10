# دفتري (Daftari)

تطبيق Android لإدارة دفتر الحسابات والديون الشخصية.

## متطلبات البناء

- JDK 17
- Android SDK Platform 35
- Android Build Tools 35.0.0
- Gradle Wrapper المرفق (Gradle 8.9)

## اختيار طريقة البناء

هذه الحزمة مخصصة لبناء Release الموقّع. شغّل workflow **Build Signed Release APK** من تبويب **Actions**:

### Release بمفاتيح التوقيع

شغّل workflow باسم **Build Signed Release APK**. أضف السرّين التاليين من إعدادات مستودع GitHub: **Settings → Secrets and variables → Actions**:

- `KEYSTORE_BASE64`: محتوى ملف `daftari.p12` بعد تحويله إلى Base64 بسطر واحد.
- `KEYSTORE_PASSWORD`: كلمة مرور ملف PKCS12.

الأمر على Linux أو Termux:

```bash
base64 -w 0 daftari.p12
```

انسخ الناتج كاملاً إلى قيمة `KEYSTORE_BASE64`. اسم ملف النص الذي حفظت فيه Base64 محلياً لا يهم؛ المهم أن تضع المحتوى في GitHub Secret بالاسم أعلاه.

المفتاح المستخدم في المشروع افتراضياً هو `daftari`. إذا كانت كلمة مرور المفتاح الخاص مختلفة عن كلمة مرور ملف PKCS12، أضف Secret اختياري باسم `KEY_PASSWORD`. لا ترفع ملف `daftari.p12` أو أي كلمة مرور إلى المستودع.

ينتج APK موقّعاً باسم `Daftari-<version>-release.apk`.

## البناء محلياً

Debug:

```bash
./gradlew clean assembleDebug
```

Release يحتاج الملف `keystore/daftari.p12` ومتغير `KEYSTORE_PASSWORD`:

```bash
KEYSTORE_PASSWORD='your-password' ./gradlew clean assembleRelease
```

إذا شُغّل Release دون مفتاح صالح، يتوقف البناء برسالة واضحة بدلاً من إنشاء APK غير موقّع عن طريق الخطأ.

## الأمان

- مجلد `keystore/` وملفات `.p12` و`.jks` مستثناة من Git عبر `.gitignore`.
- لا تضع أسرار Google أو كلمات المرور داخل ملفات Kotlin أو Gradle.
- احتفظ بنسخة آمنة من ملف التوقيع وكلمات مروره؛ يلزم نفس مفتاح التوقيع لتحديث التطبيق المثبت للمستخدمين.
