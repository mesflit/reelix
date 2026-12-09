# Reelix

GitHub Discussions tabanlı, dikey kaydırmalı kısa video (reels) uygulaması. Android, Kotlin + Jetpack Compose.

## Nasıl çalışır

| Reels özelliği | GitHub karşılığı |
|---|---|
| Gönderi | Akış reposundaki bir Discussion ("Reels" kategorisi) |
| Video dosyası | Yükleyenin kendi hesabındaki `reels-media` reposunda, `media` release'ine eklenen dosya |
| Beğeni ❤️ | Discussion'a HEART reaksiyonu |
| Yorum | Discussion yorumu |
| Hesap | GitHub girişi (OAuth Device Flow veya token) |

- Uygulama ilk yüklemede kullanıcının hesabında **herkese açık** `reels-media` reposunu ve `media` release'ini kendisi oluşturur.
- Discussion gövdesinde video linki ve `<!-- reel:URL -->` işareti bulunur.
- GitHub web arayüzünden video eklenerek açılan Discussion'lar da akışta görünür (`user-attachments` linkleri ve `.mp4/.webm/.mov` linkleri de tanınır).

## Özellikler

| Özellik | Nasıl çalışıyor |
|---|---|
| **Takip / takipçi** | Gerçek GitHub takibi (`user:follow` izni). Profillerde takipçi ve takip sayıları görünür |
| **Takip akışı** | Ana sayfada "Takip" sekmesi, sadece takip ettiğin kişilerin reellerini gösterir |
| **Profil** | Avatar, bio, reel / takip / takipçi / toplam beğeni sayıları ve reel ızgarası |
| **Keşfet** | Popüler reeller ızgarası, gündemdeki #etiketler, reel ve hesap arama |
| **#etiket ve @bahsetme** | Açıklamalarda ve yorumlarda tıklanabilir |
| **Gelen kutusu** | Reellerine gelen beğeni, tepki ve yorumlar |
| **Kaydedilenler** | Profilindeki yer imi sekmesi. Sadece bu cihazda tutulur, başkaları göremez |
| **Yorumlar** | Yorum beğenme ve "Yanıtla" (@kullanıcı ile) |
| **Oynatıcı** | Sessize alma, sürüklenebilir ilerleme çubuğu, çift dokunarak beğenme, dokunarak duraklatma |
| **Menü** | Videoyu indirme, linki kopyalama, GitHub'da açma, "İlgilenmiyorum" |
| **Yükleme** | Galeriden seçme veya kamerayla kaydetme, otomatik kapak resmi, etiket önerileri |

GitHub'ın altyapısı yüzünden mümkün olmayan özellikler: özel mesaj (DM), hikâyeler, canlı yayın, izlenme sayısı, müzik kütüphanesi ve düet. Reel silme de yok, çünkü Discussion silme yetkisi sadece repo yöneticisinde.

## Akış ve "Senin için" algoritması

Üstte üç sekme var: **Takip**, **Senin için** ve **Yeni**. "Yeni" sekmesi en yeni gönderiyi en üstte gösterir. "Senin için" sekmesi ise son 50 gönderiyi çeker ve cihazda sıralar. İzleme verisi telefonda kalır, hiçbir sunucuya gönderilmez.

```
puan = (1 + etkileşim + tazelik + yazar ilgisi + keşif) × görülme cezası
```

- **etkileşim:** beğeni + 2×yorum. Logaritmik hesaplanır, böylece çok popüler gönderiler akışı tek başına ele geçiremez.
- **tazelik:** yeni gönderiler öne çıkar, etkisi yaklaşık 3 günde söner.
- **yazar ilgisi:** sonuna kadar izlediğin (+1.2), tekrar tekrar izlediğin (+2), beğendiğin (+3) ve yorum yaptığın (+2) yazarlar yükselir. 1.5 saniyeden kısa sürede geçtiklerin düşer. Bu ilgi yaklaşık 2 haftada sönümlenir.
- **keşif:** küçük bir rastgelelik payı. Akış her seferinde birebir aynı olmaz.
- **görülme cezası:** daha önce izlediğin gönderiler geriye düşer (×0.2), hızlı geçtiklerin en sona gider (×0.1).
- Son adımda aynı yazarın gönderileri art arda gelmesin diye sıralama karıştırılır.

## Video boyutu

Ekran oranına yakın videolar, yani en fazla %20 kırpılması gerekenler, ekranı tamamen doldurur. Yatay, kare gibi farklı oranlı videolar ise kırpılmadan ekrana sığdırılır, boş kalan alan siyah olur. Döndürülmüş videolar ve piksel oranı farklı videolar da doğru hesaplanır.

## Kurulum

### 1. Akış reposu
1. Herkese açık bir repo oluştur (varsayılan: `mesflit/reelix-feed`).
2. **Settings → General → Features → Discussions**'ı aç.
3. Discussions'ta **Reels** adında bir kategori oluştur. Biçimi **Open-ended discussion** olmalı. "Announcement" seçilirse sadece yöneticiler gönderi açabilir.

### 2. GitHub ile giriş (isteğe bağlı ama önerilir)
1. **GitHub → Settings → Developer settings → OAuth Apps → New OAuth App**
2. Homepage ve callback URL alanlarına repo adresini yazabilirsin (Device Flow'da callback kullanılmıyor).
3. Oluşturduktan sonra **Enable Device Flow** kutusunu işaretle.
4. **Client ID**'yi kopyala. Client secret gerekmiyor.

Client ID girilmezse uygulama yine çalışır. Bu durumda kullanıcı **classic personal access token** (`public_repo` izniyle) yapıştırarak giriş yapar.

### 3. Uygulama reposu ve derleme
Bu klasörü bir repoya (örn. `mesflit/reelix`) yükle, sonra **Settings → Secrets and variables → Actions → Variables** bölümüne şunları ekle:

| Değişken | Örnek | Varsayılan |
|---|---|---|
| `OAUTH_CLIENT_ID` | `Ov23li...` | `Ov23liXZYeKLBuAxKqcJ` (Reelix OAuth App) |
| `REELS_FEED_REPO` | `mesflit/reelix-feed` | `mesflit/reelix-feed` |
| `REELS_FEED_CATEGORY` | `Reels` | `Reels` |

Her push'ta Actions bir debug APK derler. APK, çalışmanın **Artifacts** bölümünden indirilir.

Yerel derleme: `./gradlew assembleDebug` (aynı değişkenler ortam değişkeni veya `-P` ile verilebilir).

## Sınırlar
- Video başına en fazla 200 MB (uygulama sınırı; GitHub release dosyaları 2 GB'a kadar izin veriyor).
- GraphQL sınırı kullanıcı başına saatte 5000 puan. Normal kullanımda bu sınıra yaklaşılmaz.
- Paylaşılan her şey herkese açıktır. Silmek için Discussion GitHub'dan, video da `reels-media` release'inden silinir.

## Lisans

Copyright (C) 2026 Mesflit

Bu program özgür yazılımdır: Free Software Foundation'ın yayımladığı **GNU Genel Kamu Lisansı sürüm 3** (veya isteğe bağlı olarak daha sonraki bir sürüm) koşulları altında yeniden dağıtabilir ve/veya değiştirebilirsiniz. Tam metin için [LICENSE](LICENSE) dosyasına bakın.

Kısaca: kodu kullanabilir, değiştirebilir ve dağıtabilirsiniz, ama bu kodu kullanan her uygulama da GPL-3.0 ile açık kaynak olarak yayımlanmalıdır.
