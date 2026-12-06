# HNC v12.4.0 coğrafi doğrulama

## Veri

GeoNames `cities500.zip`, 4 Aralık 2026 tarihli arşiv. 237.596 girdi doğrulandı, 226.665 yerleşim indekslendi. 10.931 girdi elendi: 10.860 yerleşim bölümü (PPLX), 40 terk edilmiş yer (PPLQ), 22 tarihsel yer (PPLH), 9 yıkılmış yer (PPLW). Arşiv JAR içinde değiştirilmeden bulunur. Ayrıntılar ve SHA-256 [NOTICE.txt](src/main/resources/geography/NOTICE.txt) dosyasında.

## MOTFE koordinat karşılaştırması

Yerel kalibrasyon 73.728 × 36.864 blok. Başlangıç X/Z 0/0. Boylam arttıkça X artıyor, enlem arttıkça Z azalıyor. Dönüşümde derece başına 204,8 blok kullanılıyor ve sonuç en yakın bloğa yuvarlanıyor. MOTFE web hesaplayıcısı, 15 yerleşimde aynı enlem ve boylam girildiğinde bu dönüşümle birebir eşleşti. Aşağıdaki tablo ZIP içindeki tam hassasiyetli kayıtları kullanır. Web kontrolünde üç ondalığa yuvarlanmış girdiler Berlin ve Ankara için X değerini bir blok değiştirdi.

| Yerleşim | X | Z | Yerel tile (z0) |
| --- | ---: | ---: | --- |
| Kumanovo | 4447 | -8629 | 17_-34 |
| Skopje | 4389 | -8601 | 17_-34 |
| Belgrade | 4191 | -9176 | 16_-36 |
| Istanbul | 5929 | -8400 | 23_-33 |
| Ankara | 6729 | -8176 | 26_-32 |
| Berlin | 2746 | -10757 | 10_-43 |
| London | -26 | -10549 | -1_-42 |
| Paris | 481 | -10005 | 1_-40 |
| Rome | 2562 | -8579 | 10_-34 |
| Moscow | 7704 | -11418 | 30_-45 |
| New York City | -15156 | -8338 | -60_-33 |
| Tokyo | 28609 | -7309 | 111_-29 |
| Sydney | 30967 | 6936 | 120_27 |
| Buenos Aires | -11956 | 7089 | -47_27 |
| Cape Town | 3773 | 6948 | 14_27 |

15 hedefte yerel tile ve şeffaf olmayan piksel bulundu. Piksel rengi biyom doğrulaması olarak kullanılmadı. Üretim dünyasının Anvil kayıtlarıyla kara ve su testi ayrıca gerekiyor. Hesaplayıcı karşılaştırması [MOTFE Coordinate Calculator](https://earth.motfe.net/coords/CoordinateCalculator.html) üzerinden yapıldı.

## Tekrarlanabilir testler

`gradlew build` derlemeye ve bağımsız atlas indeks testine girer. `tools/test-geography-dedicated.ps1` her grup için yeni bir test dünyası oluşturur. `-ServerTemplate` parametresi Forge sunucusu argüman dosyası, önceden kabul edilmiş EULA dosyası ve OPaC JAR'ı içeren bir test şablonunu, `-Calibration` gerçek haritanın kalibrasyon dosyasını alır. `-Group` ile earth, shop, travel veya war grubu seçilebilir.

Dedicated testleri Forge 47.4.28 ve Java 17 üzerinde düz test dünyalarında, soket dinleyicisi kapalı test düzeneğiyle çalıştırıldı. Normal sunucu denemesinde çalışma ortamı yerel ağ soketine izin vermedi. Bu yüzden iki gerçek Minecraft istemcisi, görsel arayüz, istemci–sunucu paket akışı ve yüksek oyuncu yükü doğrulaması açık.
## Uygulanan davranış

- Kuruluş önizlemesi sunucunun oyuncu konumuyla hesaplanır. Aynı GeoNames ID yalnızca bir town UUID'sine bağlanır. Onay konumunu, ilk claim uygunluğunu ve tahsilatı tekrar kontrol eder. Başarılı kuruluş tek OPaC chunk kaydeder.
- Varsayılan kuruluş yarıçapları nüfus dilimlerine göre 4, 7 veya 12 bloktur. Çakışmada admin alanı, kaynak gösterilen sınır ve merkez çemberi sırası kullanılır. Aynı öncelikte daha yakın merkez seçilir. Farklı merkezlerin tam orta noktasında kuruluş reddedilir. Aynı bloğa yuvarlanan eş öncelikli merkezlerde başkent, daha sonra nüfusu yüksek yerleşim, son olarak küçük GeoNames kimliği önceliklidir. Aynı chunk içindeki fiili claim sahipliği OPaC ile denetlenir.
- Harita sorguları görünür bölgeye ve etiket yoğunluğuna göre sınırlanır. Oyuncuların town sınırları ayrı kalır. Şehir katmanı arama, filtre, sağ tık kartı, kuruluş alanı ve waypoint sağlar. Açık deniz ve sıvı yüzey kontrolü kuruluş sırasında sunucu tarafından yapılır. Henüz yüklenmemiş arazide harita uygunluğu, mevcut claim ve sınır bilgisine dayanır.
- Tarihsel mod belirtilen yılda geçerli altı kaynaklı adı kullanabilir. Yönetici mevcut bağı düzeltebilir veya yapılandırılmış adı açıkça uygulayabilir. Veri güncellemesi kurulmuş town'ları otomatik yeniden adlandırmaz.
- Genişletilmiş komut ve yapılandırma listesi [README.md](README.md) içinde. Admin panelinde merkez, yarıçap ve kuruluş izni düzenlenebilir. Doğrulanmış çokgenler ve ek yerleşimler sunucu dosyalarından tanımlanır.


## Sonuçlar

| Kontrol | Sonuç |
| --- | --- |
| Java 17 Gradle build ve reobfJar | Başarılı |
| İndeks testi | Aksan, eşanlamlı ad, aynı adlı farklı yerleşim, çakışma, koordinat gidiş-dönüşü, tarih aralığı ve çokgen geçti |
| Gerçek GeoNames arşiviyle test dünyasında kuruluş | Kumanovo ve Berlin, tek ilk claim, bekleyen iki kuruluştan yalnızca birinin tamamlanması, su üzerinde kuruluş, boş alan/özel ad reddi ve altın bakiyesi geçti |
| Kayıt ve yeniden başlatma | GeoNames bağı, town UUID'si, seyahat politikaları ve dükkân kayıtları korundu |
| Nation oluşturma ve isim değiştirme | Özel nation adlarıyla geçti |
| Seyahat, dükkân ve savaş | Dedicated test kuruluş ve yeniden başlatma aşamaları geçti |
| Fiziksel seçim | Kuruluş, sandığa teslim ve yeniden başlatma doğrulaması geçti |
| Üretim dünyası ve ağ | Üretim Anvil arazisiyle kuruluş, iki gerçek istemci, harita arayüzü ve canlı yük testi açık |

Üretilen dosya `build/libs/historical_nations-12.4.0.jar`. SHA-256 `7dc65d9ce8dc3a128102fc22bc5922b724309ac01bf4165e0ac644a59db286b0`.

