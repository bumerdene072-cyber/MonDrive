# MonDrive

Android автомашины дэлгэцэд зориулсан Java апп. Android 5.0+ (API 21).

## APK угсралт

`.github/workflows/release.yml` нь `main` руу push хийхэд APK угсарна. `Actions` дотор `MonDrive-APK` artifact татаж авна. Android SDK Platform 34, Build Tools 34.0.0, JDK 17 ба Python 3 ашигладаг.

Албан ёсны шинэчлэгдэх APK гаргахын тулд GitHub repository Settings → Secrets and variables → Actions-д тогтвортой keystore-ийн `KEYSTORE_B64`, `KEYSTORE_PASS` secrets нэмнэ. Эдгээр байхгүй үед workflow туршилтын түлхүүрээр гарын үсэг зурж artifact гаргадаг бөгөөд өмнөх суулгалтыг шинэчлэхгүй байж болно. Releases рүү нийтлэхэд гарын үсгийн нууц утгууд болон `Run workflow → publish` сонголт хэрэгтэй.

**Keystore болон нууц үгийг repository-д хэзээ ч commit хийхгүй.**

## Сувгууд

`app/assets/channels.json` файлыг өөрчилж сувгуудын мэдээллийг шинэчилнэ.

## Шинэчлэх сервер

`Config.java` дахь `REPO` нь `bumerdene072-cyber/MonDrive`.
