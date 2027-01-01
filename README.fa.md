# راه‌اندازی سریع ADB Signal Monitor

[دانلود پروژه](https://github.com/ohmydevops/adb-signal-monitor/archive/refs/heads/main.zip) · [صفحه معرفی](https://ohmydevops.github.io/adb-signal-monitor/)

### پرامپت برای ایجنت

```text
مخزن https://github.com/ohmydevops/adb-signal-monitor را کلون کن. سیستم‌عامل را تشخیص بده و پیش‌نیازهای لازم را نصب کن. برای اتصال اندروید با کابل یا وای‌فای قدم‌به‌قدم راهنمایی‌ام کن، اتصال ADB و داده‌های زنده را بررسی کن و در پایان لینک محلی داشبورد را بده.
```

### نصب دستی

۱. فایل ZIP را استخراج کن. [پایتون ۳٫۹ یا بالاتر](https://www.python.org/downloads/) را نصب کن و پوشه‌ی [platform-tools](https://developer.android.com/tools/releases/platform-tools) را کنار فایل monitor.py قرار بده.

۲. در ویندوز Monitor.cmd و در مک Monitor.command را باز کن. در لینوکس از داخل پوشه پروژه دستور زیر را اجرا کن.

```sh
sh Monitor.sh
```

۳. در [راهنمای اتصال](http://127.0.0.1:8765/#connect) کابل یا وای‌فای را انتخاب کن. در اتصال بی‌سیم، پورت جفت‌سازی ممکن است با پورت اتصال فرق داشته باشد. کد جفت‌سازی را فقط در ترمینال خودت وارد کن.

۴. در کروم یا اج از [تنظیمات](http://127.0.0.1:8765/#settings) برنامه را نصب کن. برای پایش زنده ترمینال را باز نگه دار. تست سرعت به نصب ابزار جداگانه روی گوشی نیاز دارد.
