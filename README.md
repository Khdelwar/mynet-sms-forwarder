# MyNet SMS

bKash/Nagad-এ টাকা আসার SMS ফোন থেকে ERP-তে পাঠায় (`POST /webhooks/payment-sms`)।

- **নেট না থাকলে** SMS জমা থাকে, নেট এলে নিজেই যায়। ERP-তে সমস্যা হলে ১০ বার চেষ্টা করে, তারপর "ব্যর্থ"।
- **Resend** প্রতিটা না-যাওয়া SMS-এ, আর একসাথে সবগুলোর জন্য "সব Resend"। অ্যাপ খুললেও ব্যর্থগুলো আবার যায়।
- **অ্যাপ বন্ধ থাকা অবস্থায় আসা SMS** inbox থেকে খুঁজে নেয় (অ্যাপ খুললে, ফোন চালু হলে, আর মোটামুটি প্রতি ১৫ মিনিটে)।
- **একই SMS দুবার নেয় না।** ERP-ও TrxID দেখে Duplicate আটকায়।
- **OTP, offer, আর টাকা পাঠানোর SMS ফোন থেকে বের হয় না।** শুধু টাকা আসার SMS যায়।
- দুই SIM-এ দুই নম্বর আলাদা করে।

Android 6.0 বা তার উপরে চলে।

## বসানো
1. [Releases](../../releases/latest) থেকে `MyNet-SMS.apk` নামিয়ে install করুন।
2. ERP → Payment gateways → SMS forwarder থেকে ফোনটার জন্য নতুন device token বানান।
3. অ্যাপের সেটিংসে URL, টোকেন আর bKash নম্বর দিন, তারপর "সংযোগ পরীক্ষা"।
4. একই পাতার তিনটা অনুমতি দিন: SMS, Battery, Autostart।

টোকেন, নম্বর বা signing key কখনো এই repo-তে রাখবেন না। এগুলো শুধু ফোনে আর GitHub Secrets-এ থাকে।

## Build
`main`-এ push হলে GitHub Actions test চালায়, APK sign করে, আর release বানায়। Secrets: `KEYSTORE_B64`, `KEYSTORE_PASSWORD`।
