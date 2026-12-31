# Kıta yolculuğu · HNC 14.3.1

Sunucu ve istemcilerde aynı Historical Nations Core sürümünü kullanın. Minecraft 1.20.1, Forge 47.4.28, Java 17 ve OPAC 0.33.0 ile derlenmiştir. Kıta yolculuğu HNAUTH 0.1.1 oturum API'sini kullanır. HNAUTH olmadığında veya doğrulama başarısız olduğunda bu özellik kapalı kalır.

## Oyuncu akışı

HNAUTH oturumu açıldıktan sonra sunucu hesap kimliğine göre ilk yolculuğu kontrol eder. Haritadan bir kıtaya veya adına tıklayıp **Yola çık** düğmesine basın. İlk yolculuk tamamlanana kadar kapatılan seçim ekranı oyun ekranına dönüldüğünde yeniden açılır. Daha önce bu dünyada kıta yolculuğu yapmamış mevcut hesaplar da ilk seçim ekranını görür.

Sonraki yolculuklar için HNC ana ekranındaki **Kıta seç** düğmesini veya **Y** tuşunu kullanın. Tuşu Minecraft'ın tuş atamaları ekranında değiştirebilirsiniz. Başarılı yolculuk, bu dünyadaki HNAUTH hesabına kaydedilir. Karakter ölümü, oturum kapatma ve sunucu yeniden başlatma bu kaydı sıfırlamaz.

## Sunucu ayarları

Dünya klasöründeki `serverconfig/historical_nations-rtp.toml` dosyasını düzenleyin.

| Ayar | Varsayılan | İşlev |
| --- | ---: | --- |
| cooldownSeconds | 900 | Başarılı yolculuktan sonra bekleme süresi |
| delaySeconds | 5 | Aramadan önce bekleme süresi |
| cancelOnMovement | true | Başlangıçtan 0,1 bloktan fazla uzaklaşınca iptal |
| restrictDuringWar | true | Savaşa katılan ülke veya bağımsız kasaba üyelerine engel |
| maxAttempts | 32 | En fazla aday bölge sayısı |
| searchSeconds | 30 | Sunucu tiklerine göre arama süresi |

İlk seçimde önceki bir kıta yolculuğunun bekleme süresi aranmaz. Çatışma, hapis ve savaş kuralları geçerlidir. Boyutlar arası yolculuk kapalıdır. Kayıtlar dünyanın `data/hnc_continental_rtp.dat` dosyasındadır.

## Harita ve güvenlik

Mevcut doğrulanmış 1:500 MOTFE kalibrasyonu ve HNC coğrafya dizini gerekir. Kıyı maskesi mevcut haritanın z4 katmanından üretilmiştir. Bir hücre 16 × 16 bloğu temsil eder. Kıta ayrımları `tools/ContinentalAtlas.java` içindeki çizgilerle belirlenir. Maskeyi yeniden oluşturmak için proje kökünde `java tools/ContinentalAtlas.java D:/HeartsOfSteel/MapTiles/minecraft_overworld/z4` çalıştırılabilir. Normal kullanımda bu işleme gerek yoktur.

MOTFE haritasındaki eski bölgeler, arazi blokları diskte bulunduğu halde `liquid_carvers` aşamasında kayıtlı olabilir. 14.3.1, koordinatları ve blok verilerini doğruladıktan sonra Minecraft'ın bu arazileri yükleyip tamamlamasına izin verir. Boş ve eksik bölgeleri atlar. Aynı anda en fazla dört aday işlenir. Işınlanma ancak bölge tamamen yüklendikten ve güvenlik denetiminden geçtikten sonra gerçekleşir. Başarısız arama oyuncuyu yerinde bırakır ve elenme nedenlerini sunucu günlüğüne yazar.

Her aday bölgede 64 olası iniş merkezi değerlendirilir. Her merkez için 9 × 9 alanda yükseklik, sıvı ve biyom denetlenir. Komşu sütunlar arasında bir bloktan yüksek basamak kabul edilmez. Doğal ağaçların altındaki açık zemin değerlendirilir. Sunucu sınırları, OPAC ve HNC sahipliği, işgal, savaş bayrakları ve baş mesafesi de denetlenir. Yeni oyuncu yerleştirmeleri kaydedilir. Eski yapılar için blok varlıkları, bölgede geçirilen süre ve doğal yüzey denetimi kullanılır. Geçmişte doğal malzemelerle yapılmış işaretsiz bir yapının kimin tarafından yapıldığı her zaman saptanamaz.

## Doğrulama

Gerçek arazi testi için ayrı bir test dünyasına örnek bölgelerin kopyalarını ve mevcut kalibrasyonu koyun. Test sunucusunun kökündeki `points.txt` dosyasında her satır `SITE <kıta numarası 0–6> <örnek numarası> <chunk X> <chunk Z>` biçimindedir. `-Dhn.test.phase=rtpEarth` aşaması yedi kıtanın her birinde en az bir güvenli konum arar. Üretim dünyasında test JAR'ını çalıştırmayın.

İstemci deneyi için `build/rtp-widgets/options.txt` içinde `lang:tr_tr` ve `guiScale:2` ayarlayın. `gradlew.bat runClient -PhnTestClient=HnNetA -PhnRtpWidgets` ile dört ekran genişliğinde düğme yerleşimini, yedi kıtada doğrudan harita tıklamasını ve okyanus tıklamasının reddini sınayın.

`gradlew.bat --offline build integrationJar` ile sürüm ve test JAR'larını oluşturun. Test JAR'ı yalnızca ayrı bir test sunucusuna aittir. Boş bir düz dünyada aynı kalibrasyonla önce `-Dhn.test.phase=rtpSetup`, sonra aynı dünyada `-Dhn.test.phase=rtpRestart` kullanın. Bu testler yedi kıtada 3.500 örnek, arazi tehlikeleri, doğrulanmamış oyuncu, bekleme süresi ve kalıcı hesap kaydını denetler. `rtpLive` aşaması HNAUTH test sunucusunda aynı aday dizisini yeniden oynatmak için ayrılmıştır.
