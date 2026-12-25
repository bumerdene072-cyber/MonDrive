# MonDrive

Android автомашины дэлгэцэд зориулсан апп. Android 5.0+.

## APK угсрах

Эх кодыг repository-ийн үндсэн хавтаст байршуулна. `.github/workflows/release.yml` нь `main` руу push хийх үед APK угсарна.

GitHub **Actions** → **Build MonDrive APK** → **MonDrive-APK** artifact хэсгээс APK татна.

## Албан ёсны шинэчлэлт

Тогтвортой гарын үсэгтэй хувилбар гаргахын тулд Settings → Secrets and variables → Actions хэсэгт `KEYSTORE_B64` болон `KEYSTORE_PASS` secrets нэмнэ. Эдгээр байхгүй бол түр signing key-ээр тест APK гаргана; энэ APK нь өмнө суусан хувилбарыг найдвартай шинэчлэх боломжгүй.

**Keystore, нууц үгийг GitHub repository-д commit хийхгүй.**

## Суурь эх код

MonDrive эх кодын `Config.java` доторх GitHub REPO заавал `bumerdene072-cyber/MonDrive` байна.

