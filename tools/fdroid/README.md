# F-Droid'e başvuru

Uygulama F-Droid'e hazır: kapalı kaynak bağımlılık yok, sürüm numaraları `app/build.gradle.kts`'de
sabit yazılı, mağaza metinleri `fastlane/metadata/android/` altında.

## Başvuru (GitLab hesabı gerekir)

1. https://gitlab.com/fdroid/fdroiddata adresinde **Fork** düğmesine bas.
2. Fork'unda yeni bir dal aç ve `metadata/com.mesflit.reelix.yml` dosyasını oluştur;
   içeriğine bu klasördeki `com.mesflit.reelix.yml`'yi yapıştır.
3. Merge Request aç. Şablondaki kutuları doldur (uygulama açık kaynak, kapalı bağımlılık yok, vb.).
4. F-Droid'in derleme sunucusu uygulamayı derler; sorun çıkarsa MR'da yazarlar. İnceleme
   birkaç gün ile birkaç hafta sürebilir.

Kendi yapmak istemezsen alternatif: https://gitlab.com/fdroid/rfp/-/issues adresinde
"Request For Packaging" konusu açıp repo linkini verebilirsin; gönüllüler hazırlar ama daha yavaştır.

## Yeni sürüm yayınlamak

```sh
tools/bump_version.sh 2.1.1          # version.txt + build.gradle.kts
# fastlane/metadata/android/en-US/changelogs/20101.txt (ve tr-TR) yaz
git commit -am "v2.1.1" && git push  # GitHub Release + v2.1.1 etiketi otomatik
```

F-Droid yeni etiketi kendiliğinden fark eder (UpdateCheckMode: Tags) ve birkaç gün içinde yayınlar.

## Bilinmesi gerekenler

- **NonFreeNet uyarısı:** Uygulama GitHub'a bağlı olduğu için F-Droid'de "kapalı ağ hizmetine bağlı"
  uyarısıyla listelenir. Bu normal, uygulamayı engellemez.
- **İmza:** F-Droid uygulamayı kendi anahtarıyla imzalar. GitHub'dan kurulan sürümle F-Droid sürümü
  birbirinin üzerine güncellenemez; geçmek için önce kaldırıp yeniden kurmak gerekir.
- **Ekran görüntüleri:** `fastlane/metadata/android/en-US/images/phoneScreenshots/` klasörüne
  1.png, 2.png ... olarak eklenir.
