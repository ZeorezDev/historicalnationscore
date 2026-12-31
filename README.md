# Historical Nations Core — v14.4.0

## İşlevsel Arsalar, Mülkiyet Modelleri, Kiralama ve Mülkiyet Pazarı

Historical Nations Core, yeni bir arsa türü veya ikinci bir arazi çerçevesi eklemeden mevcut **13 arsa/3B quarter türünün tamamını** (`RESIDENTIAL`, `APARTMENT`, `SHOP`, `INDUSTRIAL`, `EMBASSY`, `INN`, `PUBLIC`, `ARENA`, `WILDS`, `BANK`, `JAIL`, `STATION`, `FARM`) işlevsel hale getirir ve ideolojiye bağlı mülkiyet politikalarıyla birleştirir:

- **4 Mülkiyet Modeli (`PROPERTY_SYSTEM.md`):** `PRIVATE` (Özel), `MUNICIPAL` (Belediye), `STATE` (Devlet) ve `COLLECTIVE` (Kolektif — roller, izinler ve ortak hazine). Yasal mülkiyet, kiracılık ve kamu tahsisinden ayrılır; `FARM` ve `INDUSTRIAL` sistemleriyle tek paylaşımlı çözümleyici üzerinden eşgüdümlü çalışır.
- **İdeolojik Mülkiyet Politikaları, Vergili Satışlar, Kiralamalar ve Kamu Konutları (`PROPERTY_MARKET_AND_RENTALS.md`):** 10 ideolojiye özel yapılandırılabilir satış/kira vergileri, yabancı satın alma/kiralama kuralları, kira tavanları, hükümet satış onayı ve 2 yeni Meclis politika alanı (`PROPERTY_OWNERSHIP_POLICY`, `HOUSING_RENTAL_POLICY`). İdeoloji değişimi asla özel mülke el koymaz; üst parsel satışı içindeki bağımsız 3B Quarter'ları devretmez. Kalıcı kira sözleşmeleri iade edilebilir `ESCROW` depozito, ödemesiz ek süre ve kira bitiminde güvenli eşya alma penceresi sunar; belediye/devlet/kolektif konutlar ücretsiz veya hazine destekli tahsis edilebilir.
- **Evrensel Arsa Yönetimi ve Mülkiyet Pazarı:** `/plot gui` ve `/quarter gui` ile 8 sekmeli HOI4 tarzı yönetim ekranı; `/plot market`, kasaba ve ulus panoları üzerinden filtrelenebilir 5 sekmeli **Mülkiyet Pazarı** ve ışınlanmadan haritada konum gösterimi (`PoliticalMapScreen`).
- **Mülkiyet Belgeleri:** [PROPERTY_SYSTEM.md](PROPERTY_SYSTEM.md) · [PROPERTY_MARKET_AND_RENTALS.md](PROPERTY_MARKET_AND_RENTALS.md) · [PROPERTY_TEST_REPORT.md](PROPERTY_TEST_REPORT.md)

## Tarımcılık (Agraryanizm), Tarımsal İdeolojiler ve Çiftlik Parseli Sistemi

Historical Nations Core, mevcut `FARM` arsa ve 3B `FARM` quarter mimarisini (`PropertyBook.effectiveParcel`), ideoloji motorunu, NPC işgücünü, ticareti, günlük maliyeyi ve isteğe bağlı eşlikçi modları (**Historical Nations Seasons**, **Villager Workers**, **Create 6.0.8**, **Historical Nations Arsenal / Immersive Vehicles**) tek bir sunucu yetkili tarım ekonomisinde birleştirir:

- **Yeni İdeoloji — Tarımcılık (`AGRARIANISM` / *Tarımcılık (Agraryanizm)*):** Zeytin yeşili tema, Wikimedia Commons buğday demeti arması (`IDEOLOGY_ASSET_CREDITS.md`), tüm çiftlik türlerinde güçlü mahsul (`+%30`), hasat verimi (`+%25`), hayvancılık (`+%30`) ve yakıt/altyapı/ihracat avantajları; ağır ve askerî sanayi ödünleriyle dengelenmiştir.
- **10×4 İdeoloji × İşletme Matrisi ve Çiftlik İşletmeleri (`FARM_ENTERPRISES.md`):** Mevcut `FARM` parselleri üzerinde `PRIVATE_FARM` (Özel Çiftlik), `MUNICIPAL_FARM` (Belediye Çiftliği), `STATE_FARM` (Devlet Çiftliği) ve `COLLECTIVE_FARM` (Kolektif Çiftlik) sınıflandırmaları, çoklu parsel tarım işletmeleri (alttaki parselleri birleştirmeden/silmeden), gönüllü kooperatif üyeliği ve mülkiyet koruması (ideoloji değişimi özel mülke el koymaz). Komünizm kamu ve kolektif çiftliklerde yüksek büyük ölçekli üretim (`+%35` büyüme/verim, `+%20` makine, `+%20` belediye depo kapasitesi) sağlar.
- **Gerçek Oynanış, İklim ve Eşlikçi Mod Entegrasyonu (`COMPATIBILITY.md`):** Tek yetkili hasat verimi kancası (`CropHarvestYieldMixin`, Silk Touch / oyuncu yerleştirmesi / aynı-tick kopyalama korumalı), hayvancılık kancaları, canlı HNS iklim/sera/don kısıtlaması (`Base × Climate × National × Infra`; don=0 kuralı), `/farm` komutları, 10 bölümlü **Çiftlik Yönetimi Arayüzü (`FarmManagementScreen`)** ve Ulusal Siyaset Panosu **Tarım (`Agriculture`)** sekmesi.
- **Tarım Belgeleri:** [AGRICULTURAL_SYSTEM.md](AGRICULTURAL_SYSTEM.md) · [FARM_ENTERPRISES.md](FARM_ENTERPRISES.md) · [FARM_PLOT_INTEGRATION.md](FARM_PLOT_INTEGRATION.md) · [IDEOLOGY_MODIFIERS.md](IDEOLOGY_MODIFIERS.md) · [AGRICULTURAL_BALANCING.md](AGRICULTURAL_BALANCING.md) · [COMPATIBILITY.md](COMPATIBILITY.md) · [AGRICULTURAL_TEST_REPORT.md](AGRICULTURAL_TEST_REPORT.md)

## Kapsamlı İdeoloji, Hükümet, Anayasa ve Siyasi Sistem Yenilemesi

Historical Nations Core, tüm 10 ideolojiyi (`Liberalism`, `Conservatism`, `Social Democracy`, `Socialism`, `Communism`, `Fascism`, `Monarchism`, `Nationalism`, `Agrarianism`, `Non-Aligned`) salt etiket olmaktan çıkararak dengeli, veri odaklı ve sunucu yetkili bir tarihsel siyaset simülasyonuna dönüştürür:

- **İşlevsel Ulusal Etki Motoru (`IDEOLOGY_MODIFIERS.md`):** İdeolojiler, hükümet türleri, 15 ulusal politika alanı ve istikrar/meşruiyet koşulları; ticaret tarifeleri, günlük maliye, claim inşaat maliyeti, tarım/göç/memnuniyet, mülkiyet izolasyonlu kamu/özel fabrika verimliliği (yabancı fabrikalar hariç), askerî seferberlik/bakım, diplomasi ve siyasi reform sürelerini doğrudan etkiler. Henüz HNC içinde teknoloji ağacı olmadığından araştırma etkisi dürüstçe `[API]` olarak işaretlenir ve `NationalModifierApi` üzerinden eşlikçi modlara açılır.
- **Yetkili Seçim Politikaları ve Demokratik Korumalar (`IDEOLOGY_SYSTEM.md`):** `MANDATORY`, `OPTIONAL` ve `DISABLED` seçim politikaları sunucu tarafında tüm komut, GUI ve ağ paketlerinde zorunlu tutulur. Demokratik hükümetlerde periyodik seçimler kapatılamaz; otoriter/tek parti düzenleri yönetici tarafından yapılandırılabilir. Mevcut fiziksel oy kabini, oy pusulası ve D'Hondt parlamento sistemi aynen korunur.
- **İstikrar, Meşruiyet ve HOI4 İdeolojik Destek Grafiği:** 0–100 ölçeğinde Ulusal İstikrar ve Hükümet Meşruiyeti, toplamı kesin `%100.0` olan dairesel HOI4 pasta grafiği (gerçek oyuncu verisi ile simüle NPC nüfusunu açıkça ayırır), 1936–1950 Tarihsel Takvimiyle çalışan geçici hükümet (caretaker) geçişleri ve bekleme süreleri.
- **Grand-Strategy Arayüzler ve Wikimedia Commons İkonları (`IDEOLOGY_ASSET_CREDITS.md`):** `/politics` veya `/politics overview` ile 4 sekmeli Ulusal Siyaset Panosu, `/politics ideology` ile yeniden tasarlanmış İdeoloji ve Hükümet Seçim Ekranı (onay penceresi ve yapılandırılabilir Nötr İkon Paketi dahil), `/nation createwith <ideoloji> <hükümet> <ad>` ile kuruluş seçimi ve `/hnc admin ideology ...` ile yönetici denetim araçları.
- **Belgeler:** [IDEOLOGY_SYSTEM.md](IDEOLOGY_SYSTEM.md) · [IDEOLOGY_MODIFIERS.md](IDEOLOGY_MODIFIERS.md) · [POLITICAL_BALANCING.md](POLITICAL_BALANCING.md) · [IDEOLOGY_ASSET_CREDITS.md](IDEOLOGY_ASSET_CREDITS.md) · [POLITICAL_TEST_REPORT.md](POLITICAL_TEST_REPORT.md)

## Kıta yolculuğu

HNAUTH ile ilk girişten sonra haritada bir kıta seçip **Yola çık** düğmesine basın. Sonraki yolculuklar için HNC ana ekranında **Kıta seç** düğmesini veya **Y** tuşunu kullanın. [Kurulum, güvenli iniş ve sunucu ayarları](CONTINENTAL-RTP.md).

## Belediye ve ülke bayrakları

Belediye başkanı veya ülke lideri olarak `/t info` ya da `/n info` ekranında **Yönetim → Bayrağı düzenle** yolunu izleyin. PNG veya JPEG dosyasını sürükleyin ya da **Görsel seç** düğmesini kullanın. Önizlemede görseli sürükleyerek konumlandırın, fare tekerleğiyle kırpın ve kaydedin. Aynı ekrandan bayrağı değiştirebilir veya kaldırabilirsiniz.

Bayraklar dizinlerde, siyasi harita kartlarında ve ilgili yönetim ekranlarında görünür. Belediye sınırı geçildiğinde belediye ve varsa ülke bayrağı, mevcut Towny başlığının üstünde gösterilir. Mevcut dünyalarda bayrak alanı isteğe bağlıdır. Çok oyunculu kullanım için istemciyi ve sunucuyu birlikte güncelleyin.

## Siyasi Kimlik, Özel Parti Logosu ve Görsel Parti Sistemi (v13.2.0)

Historical Nations Core v13.2.0, mevcut siyasi parti, ideoloji, fiziksel seçim pusulası, parlamento, hükümet ve Dünya Kroniği mekaniklerini yeniden inşa etmeden tam kapsamlı bir görsel siyasi kimlik katmanı ekler:

- **Özel Parti Logosu Yükleme (`/party customize`, `/party logo`):** Yetkili parti liderleri Photoshop, GIMP, Canva veya Paint.NET ile hazırladıkları logoları **Sürükle & Bırak** (`Drag & Drop`) veya render iş parçacığını dondurmayan **Yerel Dosya Seçici** (`Browse Files`) ile yükleyebilir.
- **Görsel Doğrulama ve Kırpma Stüdyosu:** Sabit `PNG`, `JPG`, `JPEG` desteği (maks. `2 MB`, maks. `2048×2048`, şeffaf PNG koruma, dama tahtası önizleme, yakınlaştırma, kaydırma, kare kırpma / tam sığdırma ve `256×256` RGBA normalleştirme). Hareketli görseller, betikler/SVG, çalıştırılabilir dosyalar ve bozuk görseller hem istemcide hem sunucuda bağımsız olarak reddedilir.
- **Kısıtlamasız HEX Parti Renkleri (`/party color <#RRGGBB>`):** İdeolojiden ve devletin harita sınır renginden bağımsız tüm `16.777.216` RGB rengi (`#000000`–`#FFFFFF`), etkileşimli HSV seçici, HEX girişi, hazır renk örnekleri ve 5 bağlamda canlı önizleme (Parti Kartı, Fiziksel Oy Pusulası, Parlamento Sandalyesi, Hükümet Etiketi, Parti Listesi).
- **Tüm Siyasi Arayüzlerde Bütünleşik Görünüm:** Fiziksel Oy Kabini oy pusulası (`EVET` mührü, mühür sesi ve Oy Sandığı akışı korunarak), Parlamento yarım daire sandalye grafiği, koalisyon ve kabine görünümleri, yenilenmiş **Siyasi Parti Profili**, `/n info`, Siyasi Dünya Haritası bilgi kartları ve olay anındaki parti logosunu/rengini tarihsel olarak koruyan **Dünya Kroniği**.
- **Yönetici Moderasyon Araçları:** `/hnc admin partylogo status|list|inspect <parti>|remove <parti> [sebep]|restore <parti>|purge|audit` ve `POLITICS_ADMIN` paneli üzerinden boyut/yükleyen/zaman inceleme, uygunsuz logo kaldırma, önceki geçerli logoyu geri yükleme ve referanssız önbellek temizliği.

## Tarihsel Takvim, Dünya Kroniği ve Tarihsel Siyasi Harita (v13.1.0)

Historical Nations Core v13.1.0, Hearts of Steel sunucusuna Hearts of Iron IV arayüz dokularıyla birebir bütünleşen kalıcı bir tarihsel zaman çizelgesi, otomatik tarih arşivi ve tarihsel siyasi harita modu kazandırır:

- **Sunucu Yetkili Tarihsel Dünya Saati (`/date`, `/calendar`):** 1 Ocak 1936 12:00 başlangıçlı, varsayılan olarak 1 gerçek gün = 7 tarihsel gün (`Hız 3 = 1.0x`) akışlı, 5 hız kademeli ve TPS'ten bağımsız saat. Minecraft gündüz/gece döngüsünden ve mevcut oyun içi seçim/savaş/ekonomi sürelerinden tamamen bağımsızdır.
- **Orijinal Hearts of Iron IV Sağ Üst Tarih HUD'ı:** `12:00, 1 Jan, 1936` biçimi, 5 yeşil/kırmızı hız çubuğu ve duraklatma çerçevesiyle sağ üstte görünür; `/calendar togglehud` ile oyuncu bazlı gizlenip açılabilir.
- **Dünya Kroniği (`/chronicle`, `/history`) ve Gazete Penceresi (`N`):** 9 sekmeli **WORLD CHRONICLE** arayüzü, yıl/kategori/önem/metin filtreleri, dağılmış devlet/şehir arşivleri, `/n info` & `/t info` içindeki **History** görünümü ve büyük olaylar için HOI4 Dünya Haberleri gazete ekranı.
- **Tarihsel Siyasi Harita (`M` → `Historical`):** Mevcut 1:500 Dünya haritasında artımlı sınır değişiklikleri ve kontrol noktalarıyla geçmiş herhangi bir tarihteki salt okunur devlet sınırlarını ve işgalleri gösterir.
- **Yönetici Komutları:** `/calendar admin pause|resume|speed <1-5>|advance <gün>|set <YYYY-AA-GG>|status|announce`, `/hnc admin calendar`, `/chronicle admin export` (JSON/CSV).
- **Özel Varlık Uyarısı:** `assets/historical_nations/textures/gui/hoi4/` altındaki dönüştürülmüş Hearts of Iron IV görsel varlıkları yalnızca özel Hearts of Steel geliştirme ve sunucu ortamı içindir; açık kaynak GitHub deposuna yetkisiz yüklenmemelidir.

## Towny Tarzı Bölge, Sınır, Parsel ve 3B Quarter Bildirimleri (v13.0.1)

Historical Nations Core v13.0.1, orijinal Towny deneyimini standart vanilla Minecraft Title, Subtitle ve Action Bar bildirimleriyle birebir sunar:

- **Sınır Başlıkları:** Bir şehre girerken veya çıkarken (yürüyerek, araç/Create treniyle, ışınlanarak veya `/t spawn` / `/n spawn` ile) vanilla Minecraft başlık/alt başlık gösterilir (ör. `Kumanovo` / `Nation of Yugoslavia`, başkentlerde `Capital City of Yugoslavia`, vahşi bölgede `Wilderness` / `Vahşi Bölge`). Aynı şehir içinde dolaşırken başlık tekrarlanmaz.
- **Klasik Towny Parsel ve 3B Quarter Bildirimleri:** Hotbar üzerindeki eylem çubuğunda klasik Towny biçiminde (`~ Kumanovo - Steel Works - [Industrial]`, `[Home]`, `[For Sale by ...: 500 YUD]`, `[Not For Sale]`, `[PlotGroup]`, isteğe bağlı `[Occupied]`) gösterilir. Aynı chunk içindeki 3B Quarter kat geçişleri (ör. 1. kat apartman → 2. kat apartman → alt parsel) anlık algılanır.
- **Kişisel Oyuncu Tercihleri (`/res toggle`):**
  - `/res toggle` — Mevcut kişisel bildirim tercihlerini gösterir.
  - `/res toggle townborder [on|off]` — Şehir/vahşi bölge sınır başlıklarını açar/kapatır.
  - `/res toggle ignoreplots [on|off]` — Parsel bildirimlerini gizler/gösterir.
  - `/res toggle ignorequarters [on|off]` — 3B Quarter bildirimlerini gizler/gösterir.
- **Sunucu Yapılandırması (`[territoryNotifications]`):** `ACTION_BAR`, `CHAT`, `BOSSBAR`, `NONE` modları, `showResidentialType`, `strictTownyMode` (birebir üst kaynak Towny varsayılanları), başlık şablonları, yer tutucular ve süre ayarları `historical_nations-server.toml` üzerinden yapılandırılabilir.

## Parlamento, Anayasa, Koalisyon ve Yasama Sistemi (v13.0.0)

Historical Nations Core v13.0.0, mevcut parti, fiziksel oy kabini/sandık, ekonomi, ticaret, seyahat, savaş ve Create sanayi sistemlerini genişleterek devletlere tam işlevli bir parlamento ve anayasa katmanı kazandırır:

- **Parlamento ve Anayasa (`/parliament`, `/constitution`):**
  - `/parliament` — 8 sekmeli **ULUSAL PARLAMENTO** arayüzünü (etkileşimli yarım daire sandalye grafiği, oyuncu cilt portreli vekil kartları ve canlı yasama oylaması) açar.
  - `/parliament establish <hükümetTürü> <sandalye> <ad>` — Mevcut devlet için anayasa şablonu ve kalıcı parlamento kurar (`3–100` sandalye; eski devletler otomatik değiştirilmez).
  - `/parliament election start|nominate|independent|open|close` — Fiziksel Oy Kabini ve Oy Sandığı zorunluluğuyla D'Hondt nispi temsil parlamento seçimleri (gerçek oyuncular, baraj desteği, bağımsızlara maks. 1 sandalye, eksik listede boş sandalye).
  - `/parliament setlocation [etiket]`, `/parliament session open|close`, `/parliament speaker <oyuncu>`
- **Hükümet, Koalisyonlar ve Bakanlıklar (`/government`):**
  - `/government form <başbakan>`, `/government coalition propose|accept|decline`, `/government confidence <yes|no|abstain>`, `/government noconfidence [vote <yes|no|abstain>]`
  - `/government appoint|dismiss <PRIME_MINISTER|FOREIGN_AFFAIRS|FINANCE|DEFENCE|INTERIOR|INDUSTRY|TRADE> <oyuncu>` — Gerçek ancak sınırlı oyun yetkileri (özel mülk/OPaC/para basma yetkisi yok; görevden alınınca anında iptal).
  - `/government budget disburse <bütçeId> <oyuncu> <miktar>` — Yalnızca parlamento onaylı kamu bütçeleri dahilinde mevcut devlet hazinesinden ödeme yapar.
- **Yasama ve Güvenli Yasa Etki Motoru (`/bill`, `/law`, `/referendum`):**
  - `/bill submit <tax|embargo|lift_embargo|budget|subsidy|citizenship|spawn_price|spawn_access|electoral|war_auth|roleplay> ...`
  - `/bill open <no>`, `/bill vote <no> <yes|no|abstain>`, `/bill ballot <no>`, `/bill sign <no>`, `/bill veto <no> <sebep>`, `/bill override <no>`
  - `/law list`, `/law repeal <yasaNo> <başlık>` — Öncelik korumalı yürürlükten kaldırma.
  - `/constitution amend <kuralAnahtarı> <değer> <başlık>` — Nitelikli çoğunluk (`2/3`) gerektiren anayasa değişikliği.
  - `/referendum create <true|false> <saat> <başlık> | <soru>` — Mevcut fiziksel Oy Kabini (`EVET`/`HAYIR` + EVET mührü) ve Oy Sandığı ile çalışan ulusal referandumlar.
  - `/hnc admin politics <devlet> resolve_bill|cancel_bill|dissolve|seats|close_referendum|audit` — Tam denetim kayıtlı sunucu yöneticisi araçları.

## Büyük Sanayi Devrimi & Create 6.0.8 Entegrasyonu (v12.5.0 – v12.7.0)

Historical Nations Core, **Minecraft Forge 1.20.1** üzerinde **Create 6.0.8** için isteğe bağlı (`mandatory = false`) kapsamlı bir sanayi, mülkiyet, istihdam, güvenlik, istatistik ve harita entegrasyonu sunar.

- **İsteğe bağlı bağımlılık:** Create 6.0.8 kurulu değilse HNC tüm şehir, devlet, ekonomi, savaş ve harita özellikleriyle sorunsuz açılır; Create'e özel mixin'ler yüklenmez. Create 6.0.8 kuruluysa endüstriyel sistem otomatik olarak etkinleşir.
- **Mevcut arazi sistemiyle tam uyum:** İkinci bir claim veya plot sistemi oluşturmaz. Mevcut `/plot set industrial`, `/quarter set industrial`, `/plot set farm` ve 3D Quarter öncelik kurallarını kullanır.
- **Güvenlik ve çalışma anı koruması:** Büyük üretim makineleri yalnızca geçerli Sanayi Arsalarında / Sanayi Quarter'larında çalışır (yerleştirme ve çalışma anında doğrulama). Drill, Saw + TreeCutter, Deployer, Harvester, Plough, Roller, Schematicannon, Contraption, Chute, Funnel, Mechanical Arm, PSI, Frogport, Fluid Pipe, Hose Pulley, OpenEndedPipe, Create konfigürasyon paketleri ve Oyuncu Dükkânı sandıkları tam 3D Plot/Quarter/Fabrika/Savaş sınırlarıyla korunur.
- **Fabrikalar ve istihdam (`/factory`):**
  - `/factory create <ad> [private|municipal|state] [sektör]` — Bulunulan geçerli Sanayi Arsası / Quarter'ında ücretsiz fabrika kaydı oluşturur.
  - `/factory manage` veya `/factory info <ad>` — 5 sekmeli **SANAYİ YÖNETİMİ** ekranını (`Genel Bakış`, `Çalışanlar`, `Makineler`, `Üretim`, `Ayarlar`) açar.
  - `/factory staff invite|accept|decline|remove|leave|list|role|perm` — Rol ve 8 ayrıntılı izinle personel yönetimi.
  - `/factory shop link|unlink` — Oyuncu Dükkânlarını fabrikaya bağlayarak yetkili Create stok beslemesine izin verir (dükkândan otomatik çekim her zaman engellidir).
  - `/factory salary offer|accept|cancel` — Varsayılan olarak kapalı (`enableAutomaticSalaries = false`) isteğe bağlı ulusal para birimli maaş anlaşmaları.
  - `/factory request` — Fabrikanın içinde yazılır; admin onayı ister. Onay gelene kadar (ve reddedilirse) fabrikadaki hiçbir Create makinesine güç gitmez (`requireAdminApproval = true`). Onaylı fabrikaya sonradan eklenen arsa ayrıca onay ister.
  - `/hnc admin industry requests|visit|approve|reject` — Bekleyen talepleri listeler, fabrikaya ışınlar, onaylar veya sebep yazarak reddeder. Onaylı bir fabrikayı `reject` etmek onayını geri alır.
  - `/hnc admin industry [suspend|resume|repair|rescan|audit]` — Yönetici sanayi teşhis ve denetim araçları.
- **Şeffaf Sanayi Gücü (`Industrial Power`) formülü:** Yalnızca makine sayısına dayanmaz; aktif fabrika sayısı, 7 günlük azalan getirili doğrulanmış üretim (tersinir blok↔külçe sıkıştırma tarifleri `0.15x` ağırlıklı), aktif sektör çeşitliliği ve aktif fabrikalarla sınırlı çalışan makine kapasitesini birleştirir.
- **Doğrulanan ve sınırlı Create üretim takibi:**

| Create 6.0.8 Mekanizması | Koruma | Doğrulanmış Üretim Takibi |
| --- | --- | --- |
| Mechanical Press (Kayış + Dünya içi) | Tam (Bölge + Yetki) | Evet |
| Mechanical Mixer & Basin Compacting | Tam (Bölge + Yetki) | Evet |
| Crushing Wheels & Millstone | Tam (Bölge + Yetki) | Evet |
| Mechanical Crafter | Tam (Bölge + Yetki) | Evet |
| Mechanical Saw (Kesim / TreeCutter) | Tam (Karton paket açma hariç) | Evet (paket açma hariç) |
| Bulk Fan Processing (Yıkama/Tütsüleme/Ergitme/Lanetleme) | Tam (Bölge + Yetki) | Evet |
| Spout Filling & Deployer Belt & Sequenced Assembly | Tam (Ara eşyalar sayılmaz) | Evet (nihai ürün) |
| Contraption / Drill / Harvester / Plough / Schematicannon / Lojistik / Sıvılar / Tren | Tam 3D Plot/Quarter/OPaC/Savaş koruması | Üretim sayacı değil (altyapı/taşıma) |

## Coğrafi town kuruluşu

[Koordinat tablosu ve test sonuçları](GEOGRAPHY-VALIDATION.md)

Haritayı **M** ile açın. *Real world settlements* katmanındaki gri noktalar gerçek yerleşimlerdir. Bir noktaya sağ tıklayıp kuruluş çemberini gösterin veya waypoint koyun. Hedefe gidince `/t create` yazın. Önizlemedeki şehir ve maliyeti kontrol edip **FOUND TOWN** seçin. Sunucu onay anında konumu, uygunluğu ve altını tekrar kontrol eder. İlk claim tek chunk'tır. Yeni claim için kasabanın mevcut arazisiyle kuzey, güney, doğu veya batıda ortak kenarı olan boş bir chunk seçip `/t claim` yazın. Tüm claim alanlarını bırakmış bir kasaba ilk chunk için bağlı olduğu şehrin kuruluş alanına dönmelidir.

**Haritadan toplu claim:** Belediye başkanı önce haritanın üst çubuğundaki **Çoklu Seçim** düğmesini açar. Mod kapalıyken sağ tık chunk seçmez. Mod açıkken boş chunk'lara sağ tıklayarak tek tek, sağ tuşla sürükleyerek alan halinde seçim yapar. Seçili bir chunk'a sağ tıklamak veya oradan sürüklemek seçimi kaldırır. Düğmeye yeniden basmak veya seçim boşken ESC modu kapatır. **CLAIM AL** toplam bedeli ve envanterdeki altını gösterir, **EMİNİM, SATIN AL** ile altın envanterden alınır. Kasabaya bitişik olmayan veya sahipli chunk'lar listeden çıkarılır. Tek seferde en fazla 256 chunk alınır; kasabanın gelişim seviyesine göre claim sınırı (`[claims.levelLimits]`: Yerleşim 16, Köy 64, Kasaba 256, Şehir 768, Metropol 5000) geçerlidir ve HNC varsayılan olarak (`grantTownClaimCapacityInOpac = true`) belediye başkanına bu seviye kadar OPAC kapasitesi tanır (kişisel OPAC claim'leri OPAC'ın kendi sınırına tabidir).

`/t location` ve `/t foundingzone` konum bilgisini verir. `/t search <ad>` sonuçlarında GeoNames ID görünür. `/t waypoint <ID>` bir hedef belirler, `/t waypoint clear` kaldırır. Aynı adlı şehirler ülke/bölge ve ID üzerinden ayırt edilir. Ülke bilgisi nation üyeliğini belirlemez.

### Dedicated server kurulumu

1. Forge 1.20.1, OPaC ve HNC v12.4.0 kurun. Haritayı kullanan istemcilere de aynı HNC sürümünü yükleyin.
2. JAR, 4 Aralık 2026 tarihli GeoNames arşivini içerir ve varsayılan konum boşsa ilk açılışta kurar. Yeni bir sürüme geçmek için sunucunun kökünde `python tools/prepare_geography.py config/geography` çalıştırın. Önceden indirilen arşiv için komuta `--archive <cities500.zip yolu>` ekleyin. Script ZIP içeriğini doğrular ve tarih, SHA-256, satır sayısı ile filtreleme nedenlerini `dataset-manifest.json` dosyasına yazar. Çalışan oyun için Python gerekmez. İsteğe bağlı GeoNames `admin1CodesASCII.txt` dosyasını ZIP'in yanına koyarsanız bölge kodları isimlerle gösterilir.
3. Dünya klasöründeki `map_tiles/calibration.json` veya yapılandırılmış tile dizini gerçek dünya ile eşleşmeli ve doğrulanmış olmalıdır. Sunucu başlangıcında ZIP'ten yerel indeks oluşturur. Veri veya kalibrasyon okunamazsa kuruluş kapalı kalır. Konsolda hatayı kontrol edin.
4. Dünya serverconfig dosyasında `[geography]` altında `datasetPath`, `maxLabels`, `namingMode` ve `referenceYear` ayarlanabilir. Varsayılan mod MODERN, yıl 1936'dır. Dünya kayıtlarındaki mevcut şehir isimleri kuruluşta sabitlenir.

### Coğrafi yönetim

Seviye 4 yetkili oyuncu `/hnc admin geography` ile paneli, `/hnc admin geography <ID>` ile bir kaydı açar. **Save at my position** seçilen yerleşimin merkezini adminin o andaki bloğuna taşır. Yarıçap 1–32 bloktur. Aynı işlemin komutu `/geo admin edit <ID> <yarıçap> <disabled>` şeklindedir. Düzenlemeler veri arşivinden ayrı, yanındaki `overrides.json` dosyasına kaydedilir. `/geo admin reload` bu dosyayı ve veri setini yeniden yükler.

Arşivde bulunmayan doğrulanmış GeoNames yerleşimlerini `additional-settlements.txt` ile ekleyebilirsiniz. Dosya ZIP ile aynı dizinde bulunur ve 19 sütunlu UTF-8 GeoNames şemasını kullanır. Var olan GeoNames kimliğini ikinci kez eklemek veri yüklemesini durdurur. Kaynak ve lisans bilgilerini dosyanın başında `#` ile başlayan satırlarda belgeleyin.

`/geo admin correct <town UUID> <ID>` yanlış coğrafi bağı değiştirir. `/geo admin alias <ID> <başlangıç> <bitiş> "<kaynak>" <ad>` tarihli ad ekler. `/geo admin applyname <ID>` yapılandırılmış adı mevcut town'a admin onayıyla uygular.

Tarihsel adlar için bir override kaydına `history` dizisi eklenebilir. Her öğede `name`, kapsayıcı `from` ve `until` yılları ile bir `source` referansı bulunur. Yıl içinde gerçekleşen ad değişimlerinde yalnızca doğrulanmış tam yılları kullanın. Varsayılan kuruluş çemberleri merkez tabanlıdır. Doğrulanmış bir sınır için override dosyasına dünya bloğu cinsinden `{ "x": 100, "z": -200 }` noktalarından oluşan `boundary` dizisi ve `boundarySource` bağlantısı ekleyin. Tek halka 3–48 nokta ve şehir merkezinden en fazla 64 blok uzaklık destekler. Admin tarafından yeniden konumlandırılan alanlar en yüksek önceliğe sahiptir. Admin merkezi ve yarıçapı birbiriyle çakışan yerleşimleri karada ayırabilir.

`/geo admin migration` eski şehirleri spawn konumuna göre önizler. `/geo admin link <town UUID> <GeoNames ID>` seçilen eşleşmeyi kaydeder. Göç işlemi mülkiyet, şehir adı, oyuncu üyelikleri ve banka kayıtlarını korur.

**Veri kaynağı.** GeoNames, [cities500](https://download.geonames.org/export/dump/cities500.zip), [şema ve lisans](https://download.geonames.org/export/dump/readme.txt), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). İçe aktarma nüfuslu yer kayıtlarını kullanır, PPLH/PPLQ/PPLW/PPLX kodlarını eler, isim arama anahtarları ve harita kalibrasyonundan X/Z üretir. Konumların kaynağı günümüz coğrafyasıdır. Bu sürüm OSM sınır verisi dağıtmaz.


## Oyuncu dükkânları

`/plot set shop` ile ticaret arsası olarak ayarlanmış bir alana sandık koyun. Ticarete açacağınız eşyayı elinizde tutup sandığa sol tıklayın. Dükkanınızı **Shift + sağ tık** ile açılan yönetim ekranından veya `/qs` komutuyla ayarlayın.

## Uluslararası seyahat

Belediye başkanı veya yardımcısı `/t spawn toggle` ile şehri, devlet lideri `/n spawn toggle` ile ulusal spawn noktasını yabancı ziyaretçilere açar. Varsayılan erişim kapalıdır. İki ayar birbirinden bağımsızdır. Yönetim ekranındaki **Spawn & visitor access** seçeneği aynı izinleri kullanır.

- `/t spawn price 50 TRY` şehir bankasına, `/n spawn price 100 TRY` devlet hazinesine ziyaretçi ücreti belirler. Sıfır ücretsizdir. Para kodu verilmezse resmî para birimi, o da yoksa TRY kullanılır.
- Bir şehre `/t spawn Berlin`, bir devlete `/n spawn Germany` ile veya siyasi harita ve bilgi dosyasından gidilir. Ücretli yolculuk için gösterilen tutarı bir dakika içinde onaylayın. Gerekiyorsa önce `/exchange convert <kaynak> <hedef> <miktar>` ile döviz alın.
- Kendi ülkenizde seyahat ücretsizdir. Savaşın karşı cephesi ve düşman işgali hazırlık, aktif ve duraklatılmış savaş boyunca erişimi engeller. Hasar sonrası varsayılan bekleme 15 saniyedir. Sunucu ayarları `historical_nations-travel.toml` dosyasındadır.

<img src="src/main/resources/historical_nations_logo.png" alt="Historical Nations Core amblemi" width="320">

Historical Nations Core, alternatif tarih temalı Minecraft sunucularında şehirleri, devletleri ve vatandaşlığı yönetir. Oyuncular `/hnc` üzerinden yönetim panelini açabilir. `/t info [kasaba]` ve `/n info [devlet]` bilgi dosyasını, `/t list` ve `/n list` aranabilir rehberleri açar. `/town` ve `/nation` uzun komutları da desteklenir. Her dünya kaydı kendi şehir ve devlet verisini taşır.

Rehberlerde sütun başlığına tıklayarak sıralama ölçütünü, tekrar tıklayarak yönü değiştirebilirsiniz. Nüfus çevrimdışı vatandaşları da kapsar. Arazi sütunu doğrulanmış OPAC şehir chunk’larını sayar. **Hazine (TRY)** bütün devlet hesaplarındaki bakiyelerin güncel resmî kurlarla toplam karşılığıdır. Bu karşılaştırma para dönüştürmez. Altın, gümüş ve bronz şeritler seçili sayısal sıralamada ilk üç sonucu gösterir. Bir satıra tıklayarak ayrıntıları açabilirsiniz.

Belediye ve devlet bilgi ekranlarındaki Yönetim sekmesi, üyelik ve göreve uygun işlemleri gösterir. Banka işlemlerinde miktardan sonra isteğe bağlı para kodu girilebilir. Kasaba sakinlerinin kafasına tıklayarak görevlerini ve çevrimiçi durumlarını görebilirsiniz.

| Bileşen | Bu sürüm |
| --- | --- |
| Minecraft Java Edition | 1.20.1 |
| Minecraft Forge | 47.4.28 ile derlendi ve sınandı |
| Java | 17 |
| Open Parties and Claims (OPAC) | Forge 1.20.1 için **0.33.0**, zorunlu |
| Mod kimliği | `historical_nations` |
| Sohbet dilleri | Türkçe ve İngilizce |

## Şehir değerlendirmesi

OP 4 yöneticileri `/hnc admin cities` komutuyla şehir seçebilir veya siyasi haritada bir şehre sağ tıklayıp **Şehri değerlendir** düğmesini kullanabilir. Beş kategori toplam 100 puandır. Gelişim seviyesi ayrıca seçilir. Önerilen yıldız değiştirilirse **Değerlendirme notları** sekmesinde gerekçe girilir. Aynı sekmedeki herkese açık özet, şehir dosyasında kategori puanlarıyla birlikte görünür. Önceki değerlendirmeleri tarih sırasıyla incelemek için **Değerlendirme geçmişi** düğmesini kullanın.

## Kurulum ve derleme

1. JDK 17 ile `JAVA_HOME` ayarlayın. Depo kökünde Windows için `.\gradlew.bat build`, Linux veya macOS için `./gradlew build` çalıştırın.
2. Forge 47.4.28 sunucusuna ve istemcilere `build/libs/historical_nations-12.4.0.jar` ile `open-parties-and-claims-forge-1.20.1-0.33.0.jar` kurun. Yükseltmeden önce sunucuyu kapatıp dünyayı yedekleyin ve eski Historical Nations JAR'ını değiştirin. v0.2.0 dünyasındaki her doğrulanmış şehir chunk'ı, ilk yüklemede belediyeye ait bir residential plot alır.
3. Sunucuyu açın. Oyunda `/town list` ve `/town claimstatus` komutlarıyla kurulumu deneyin. Sohbet metinleri istemcinin dil ayarını izler.

[Forge 1.20.1 indirmeleri](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.20.1.html) · [Resmî OPAC 0.33.0 paketleri](https://chocolateminecraft.com/maven/xaero/pac/open-parties-and-claims-forge-1.20.1/0.33.0/)

## Komutlar

Town adı doğrulanmış gerçek yerleşimden belirlenir. Yerleşimin kuruluş alanındaki boş chunk üzerinde, nehir ve okyanus dahil her arazi türünde town kurulabilir. Nation adları 1–32 karakter olabilir ve boşluk içerebilir. Örneğin `/nation create Balkan Federation` komutunda tırnak kullanılmaz.

| Şehir komutu | Etki |
| --- | --- |
| `/town create` | Gerçek yerleşim için kuruluş önizlemesini gösterir. Onaydan sonra varsayılan 2 altın karşılığında şehir ve ilk OPaC claim oluşturulur. |
| `/town invite <oyuncu>` | Belediye başkanı veya yardımcısı bağımsız bir oyuncuyu davet eder. |
| `/town accept <ad>`, `/town deny <ad>` | Oyuncu ilgili şehrin davetini kabul eder veya reddeder. |
| `/town leave` | Vatandaş şehirden ayrılır. Belediye başkanının önce görevi devretmesi gerekir. |
| `/town info [ad]`, `/town list`, `/town members` | Şehir bilgilerini, tüm şehirleri veya kendi şehrinizin vatandaşlarını gösterir. |
| `/town setmayor <oyuncu>` | Belediye başkanlığını aynı şehrin başka bir vatandaşına devreder. |
| `/town disband` | Belediye başkanı şehri dağıtır. Başkent için önce devlet dağıtılır. |
| `/town claimstatus` | Bulunulan boyutu, chunk koordinatlarını, OPAC sahiplik durumunu ve sahibin şehir üyeliğini gösterir. |
| `/town claim` | Belediye başkanı bulunduğu boş chunk'ı sabit 1 Altın Külçesi karşılığında şehir arazisi olarak sahiplenir. |
| `/town unclaim` | Belediye başkanı bulunduğu şehir chunk'ını bırakır. |
| `/town claims` | Kendi şehrinizin tüm boyutlardaki doğrulanmış chunk sayısını gösterir. |
| `/town claiminfo` | Bulunduğunuz chunk'ın doğrulanmış şehir adını gösterir. Kişisel claim'lerde şehir alanı boştur. |
| `/town spawn [ad]` | Kendi ülkenizdeki bir şehre veya yabancı ziyaretçilere açık bir şehre gider. |
| `/town jail <oyuncu> <dakika> [sebep]` | Başkan veya yardımcısı oyuncuyu hapse atar. Vatandaşlar her yerden, çevrimdışıyken bile hapse atılabilir. Diğer oyuncular çevrimiçi ve şehir arazisinde olmalıdır. |
| `/town unjail <oyuncu>`, `/town jail list` | Mahkûmu serbest bırakır veya mahkûmları kalan süreleriyle listeler. |
| `/town jail setspawn` | İçinde bulunulan hapishane plotunun hücre noktasını değiştirir. |
| `/town outlaw add/remove <oyuncu>`, `/town outlaw list` | Oyuncuyu kanun kaçağı ilan eder, listeden çıkarır veya listeyi gösterir. Kanun kaçağı şehir sınırlarına giremez. |
| `/town set spawn`, `/town setspawn` | Belediye başkanı bulunduğu doğrulanmış şehir chunk'ı içinde kasaba spawn noktasını ayarlar. |

| Devlet komutu | Etki |
| --- | --- |
| `/nation create <ad>` | Bağımsız bir şehrin başkanı varsayılan 128 Altın Külçesi (2 stack) karşılığında devlet kurar. Kurucu şehir başkent olur. |
| `/nation spawn [ad]` | Kendi devletinize veya yabancı ziyaretçilere açık bir devletin spawn noktasına gider. |
| `/nation set spawn`, `/nation setspawn` | Devlet lideri (başkent belediye başkanı) devlet sınırları içindeki doğrulanmış bir chunk'ta devlet spawn noktasını ayarlar. |
| `/nation invite <şehir>` | Devlet lideri bağımsız bir şehri davet eder. |
| `/nation accept <ad>`, `/nation deny <ad>` | Davet edilen şehrin belediye başkanı karar verir. |
| `/nation leave` | Başkent dışındaki bir üye şehrin başkanı şehrini devletten ayırır. |
| `/nation info [ad]`, `/nation list`, `/nation towns` | Devlet bilgilerini, tüm devletleri veya devletinizin üye şehirlerini gösterir. |
| `/nation ally <devlet>`, `/nation unally <devlet>` | Karşılıklı ittifak teklif eder / kabul eder veya mevcut ittifakı sonlandırır. |
| `/nation disband` | Devlet lideri devleti dağıtır (aktif savaşta değilse). Üye şehirler bağımsız olur ve vatandaşlarını korur. |

## Fiziksel seçim noktaları (v12.1.0)

Belediye başkanı veya seviye 3 yetkili, doğrulanmış şehir claim’inde bir `voting_booth` ve bir `ballot_box` yerleştirir. Başlangıç kotası her şehir için beş masa ve beş sandıktır. `pollingStationsPerTown` ile ayarlanır. Başkan `/politics stations` ile konumları görür. Her iki blok da üretilebilir. Masa için üst sıraya mürekkep kesesi ve kâğıt, orta sıraya üç tahta, alt sıranın kenarlarına çit koyun. Sandık için üst sıranın ortasına demir külçesi, ikinci sıraya tahta–sandık–tahta, son sıraya üç tahta koyun.

1. Ulusal seçimde devletinizdeki, belediye seçiminde şehrinizdeki bir masaya gidin. Aynı anda iki seçim açıksa masadan birini seçin.
2. Pusulada bir oy dairesini seçip mühürlemeyi onaylayın. Mühür seçim tercihini kilitler. Item yalnızca rastgele bir kimlik taşır.
3. Mühürlü pusulayı elde tutup uygun sandığa sağ tıklayın. Sandık yarığına Q ile bırakılan pusula da sahibi yakındaysa teslim edilebilir. Sunucu başarı mesajı verdiğinde oy kaydedilmiştir.
4. Pusulayı kaybederseniz aynı seçim için masaya dönüp yeniden alın. Önceki kopya geçersizleşir. Envanter doluysa yer açıp geri dönün. Süresi kapanan pusulalar sayılmaz.

Yetkili, sandığa **Shift + sağ tık** ile o sandığın teslim sayısını ve seçim süresini görebilir. `/election info`, `/election candidates`, `/election results` ve `/election history` bilgi vermeye devam eder. `/election vote` oyuncuyu seçim noktasına yönlendirir.

## Siyaset ve seçimler (v12.0.0)

`/hnc` içinden **Siyaset ve Yönetim** sekmesini açın. v11 dünyalarında ilk yapılandırmaya kadar başkent belediye başkanı devleti yönetir. İlk yönetim biçimini ve ideolojiyi lider seçer. Örneğin `/politics setup PRESIDENTIAL_REPUBLIC NON_ALIGNED` bir başkanlık cumhuriyeti kurar.

| İşlem | Oyun içindeki karşılığı |
| --- | --- |
| Parti kurmak | `/politics parties` ekranında **Create a party**. Kuruluş ücretsizdir. Parti lideri ad, kısaltma, açıklama, simge, renk ve ideolojiyi güncelleyebilir. |
| Aday olmak | Adaylık açıkken `/election run <açıklama>`. Parlamenter ve anayasal monarşi seçimlerinde parti lideri listesini sunar. |
| Oy kullanmak | Oy verme masasına sağ tıklayın. Adayın dairesini seçin, **EVET mührünü bas** düğmesine basın. Mühürlü pusulayı elinize alıp resmî oy sandığına sağ tıklayın. Oy bu son adımda sayılır. |
| Sonuçları görmek | `/election results` toplamları, yüzdeleri, katılımı ve önceki turları gösterir. Eşitlik ikinci tura gider. İkinci eşitlikte veya sıfır oyda seçim tekrarlanır. |
| Tek partili yönetim | Lider `/politics official <parti UUID>` ile resmî partiyi belirler. Seçmenler ve adaylar o partinin üyeleridir. Parti kimliği parti ekranındadır. |
| Taht ve atama | Hükümdar `/politics heir <oyuncu UUID>` ile halef belirler, `/politics abdicate` ile tahtı devreder. Askerî yönetim `/politics appoint <oyuncu UUID>` kullanır. |
| İstifa ve reform | Seçimli yönetimde `/politics resign <geçici lider UUID>` erken seçimi açar. `/politics reform <yönetim> <ideoloji>` varsayılan olarak yönetici onayına gider. |
| Belediye seçimi | Sunucu ayarını açtıktan sonra belediye başkanı `/election municipal enable` çalıştırır. Yerel pusula şehrinizdeki resmî oy verme masasında açılır. Claim devri kısıtlıysa sonuç bekler. `/election municipal transfer` aynı güvenlik koşullarını yeniden denetler. |
| Harita | Siyasi haritada **I** ideoloji etiketlerini ve aktif seçim işaretini açar. Bu katmanda ülke adına tıklayarak yönetim dosyasını açabilirsiniz. |
| Yönetici denetimi | `/politics admin` içinden ülke seçilir. Seçim başlatma, iptal ve reform onayı bir gerekçeyle kayda geçer. `/politics admin inactive <ülke UUID> <gerekçe>` yapılandırılan çevrimdışı süre dolmuşsa seçim açar. |

**Sunucu ayarları.** Dünya klasöründeki `serverconfig/historical_nations-politics.toml` kullanılır. Varsayılan görev süresi 14 gerçek gün, adaylık ve oy verme süreleri 24’er saat, asgari vatandaşlık süresi 48 saattir. Belediye seçimleri başlangıçta kapalıdır. Savaş sırasında ulusal seçimler varsayılan olarak sürer. Oyun süresi sınırını açarsanız eski dünyadaki çevrimdışı oyuncuların ilk giriş ve çıkışı kayıtlı oyun sürelerini günceller.

**Yedekleme.** Dünya yedeğine hem `data/historical_nations.dat` hem de `data/hnc-ballots/` dahil edilmelidir. İkinci dizin, sunucu son otomatik kayıttan önce kapanırsa onaylanmış oy toplamını ve katılım listesini geri yükler.

## Bayrak Savaşı, İşgal ve Barış Anlaşmaları (v11.0.0)

Historical Nations Core v11.0.0, şehir yapılarını yıkmadan cephe hattı boyunca chunk-chunk ilerleyen stratejik bir devletler arası savaş sistemi sunar:

1. **Savaş İlanı ve Hazırlık:** Devlet lideri `/war declare <devlet>` komutuyla (veya `/hnc` → **Savaş ve Diplomasi** sekmesinden) savaş ilan eder. Müttefiklere ve ateşkes süresindeki devletlere savaş açılamaz. Varsayılan **24 saat** hazırlık süresinden sonra savaş **ACTIVE** durumuna geçer.
2. **Savaş Saatleri (War Window):** Çatışmalar varsayılan olarak `Europe/Istanbul` saat diliminde **Cumartesi ve Pazar 18:00–23:00** arasında aktiftir. Pencere dışında yeni bayrak dikilemez ve devam eden sayaçlar duraklatılır.
3. **Çit ile Savaş Bayrağı Dikme:** Saldıran devletin vatandaşı, kendi sınırına (veya işgal ettiği cepheye / en fazla 3 sahipsiz wilderness chunk uzağındaki dış düşman sınırına) bitişik düşman kasaba chunk'ında açık gökyüzü gören sağlam zemine `minecraft:oak_fence` koyduğunda blok otomatik olarak **War Capture Flag** (`çit + renk değiştiren yün + meşale`) yapısına dönüşür.
4. **Ele Geçirme ve Savunma:** Varsayılan **300 saniye** boyunca en az bir saldıran oyuncunun bayrağın `32` blok yakınında kalması gerekir. Savunan oyuncular bayrağın yün veya çit bloğunu kırarak saldırıyı iptal edebilir. Şehir binaları ve sandıklar OPaC koruması altında kalır.
5. **İşgal (`OCCUPIED`) ve İlhak (`ANNEXED`):** Süre dolduğunda chunk **OCCUPIED** olur; Siyasi Dünya Haritasında (`/war map`) asıl devlet renginin üzerinde işgalci devletin diyagonal tarama deseniyle görünür ve sonraki düşman chunk'larına ilerlemek için cephe oluşturur. Kalıcı OPaC ve kasaba devri yalnızca iki devlet liderinin `/war peace <devlet>` (**Peace Treaty GUI**) ekranında aynı anlaşma sürümünü onaylamasıyla gerçekleşir; sonrasında varsayılan **48 saat** ateşkes başlar.

| Savaş komutu | Etki |
| --- | --- |
| `/war`, `/war status`, `/war list`, `/war info [devlet]` | Savaş ve Diplomasi panelini, savaş saati durumunu ve aktif savaşları gösterir. |
| `/war declare <devlet>` | Hedef devlete resmî savaş ilan eder. |
| `/war join <müttefikDevlet>` | Müttefik bir devletin devam eden savaşına onun safında katılır. |
| `/war peace <devlet>` | İşgal edilen chunk'ların iade/ilhak seçimi ve çift taraflı onay için **Peace Treaty GUI** ekranını açar. |
| `/war map`, `/war attacks`, `/war truce` | Savaş Haritası modunu, aktif saldırı bayraklarını ve kalan ateşkes sürelerini gösterir. |
| `/war admin enable\|disable\|stop\|resume\|liquidate\|inspect\|window` | OP yöneticileri için savaş sistemini açma/kapatma, işgalleri koruyarak duraklatma (`stop`) ve denetleme komutları. |

Davetler yeniden başlatmada korunur. Bir oyuncu şehre, bir şehir devlete katıldığında aynı alıcıya gönderilmiş diğer davetler temizlenir. Başkent belediye başkanlığı devredildiğinde devlet liderliği de devredilir.

## Ekonomi ve bankacılık

`/money` bakiyenizi gösterir. Örneğin `/money pay Ayse 25` hesabınızdan Ayşe’ye 25 tam birim aktarır. Dünya klasöründeki `serverconfig/historical_nations-server.toml` dosyasında `currencyName` ve `currencySymbol` varsayılan olarak Lira ve ₺ değerlerini alır. `startingBalance` varsayılanı sıfırdır. Ayar, her oyuncunun v0.4.0 ile ilk girişinde bir kez uygulanır. Eski dünyalardaki şehirler, üyelikler ve satış teklifleri korunur. Mevcut pozitif fiyatlı ilanlar yükseltmeyle satın alınabilir.

| Komut | Kullanım |
| --- | --- |
| `/town bank`, `/nation bank` | Kendi belediyenizin veya devletinizin bakiyesini gösterir. |
| `bank deposit <tutar>`, `bank withdraw <tutar>` | İki komut kökünde üyeler yatırabilir. Şehirden başkan, devletten başkent belediye başkanı çekebilir. |
| `/town bank history`, `/nation bank history` | Hesabın son 32 kaydını zaman, yetkili, hesaplar, tutar ve gerekçeyle gösterir. |
| `/town tax [set <tutar>]`, `/nation tax [set <tutar>]` | Günlük sabit vergiyi gösterir. İlgili lider tutarı değiştirir. Başkandan da vatandaş vergisi, başkentten de devlet vergisi alınır. |
| `/town upkeep [set <tutar>]`, `/nation upkeep [set <tutar>]` | Kurumun günlük bakım giderini gösterir veya değiştirir. |
| `/economy give\|take\|set <player\|town\|nation> <hedef> <tutar> [gerekçe]` | Konsol veya seviye 2 operatör hesabı düzenleyebilir. Örnek: `/economy give town "Yeni Ankara" 100 kuruluş desteği`. |
| `/economy info <player\|town\|nation> <hedef>` | Operatöre hedefin bakiyesini ve geçmişini gösterir. |

Vergi ve bakım sıfırla başlar. Sunucu, UTC takvim günü değiştiğinde sırayla vatandaş vergilerini, üye şehir vergilerini ve bakım giderlerini işler. Kapatıldığı günleri topluca tahsil etmez. Tam ödenemeyen işlem için para kesilmez. İlgili hesaplara eksik tahsilat yazılır ve çevrimiçi ilgili oyunculara haber verilir. Son işlenen gün ve bakiyeler aynı dünya kaydında tutulur.

Şehir ve devlet bakiyeleri kurumun UUID’sine bağlıdır. `bankLiquidation = "REQUIRE_EMPTY"` bakiyeli bir kurumun dağıtılmasını önler. `"PAY_LEADER"` kalan tutarı güncel lidere aktarır. Alıcının bakiyesi taşacaksa işlem durur. Belediye başkanlığı devri ve devlet üyeliği değişikliklerinde hesap korunur.

Diğer modlar sunucu iş parçacığında `EconomyApi.get(server)` üzerinden `getBalance(UUID)`, `getTownBalance(UUID)` ve `getNationBalance(UUID)` çağrılarını kullanabilir. `transfer(ServerPlayer, UUID, long)` oyuncular arası ödeme yapar. `deposit(ServerPlayer, EconomyApi.Bank, long)` ve `withdraw(ServerPlayer, EconomyApi.Bank, long)` mevcut fonları kişisel hesap ile oyuncunun bağlı olduğu kurum arasında taşır. Banka seçenekleri `TOWN` ve `NATION` değerleridir. Yetersiz bakiye, geçersiz tutar veya yetki durumunda `RuleViolation` döner. API üzerinden para basma işlemi sunulmaz.

Historical Documents 0.3.0 dağıtım JAR’ı Core sürümünü tam olarak 0.2.0’a sabitler. İki modu birlikte kurmak için Documents paketinin bağımlılık aralığının Core 0.6.0’ı kapsaması gerekir.

## Eşya ticareti ve gümrük

Satıcı ve alıcı birer devletin vatandaşı olmalı ve aynı boyutta birbirlerine en fazla sekiz blok uzakta durmalıdır. Satıcı eşyayı ana eline alır. Örneğin `/trade offer Ayse 64 500 DEM`, 64 eşyanın tamamını 500 DEM karşılığı teklif eder. Alıcıya eşya, satıcının payı, gümrük tutarı, toplam ödeme ve kabul komutu gönderilir. %10 ithalat vergisiyle alıcı 550 DEM öder. Satıcıya 500 DEM, alıcının devlet hazinesine 50 DEM geçer.

| Komut | Kullanım |
| --- | --- |
| `/trade info <id>`, `/trade accept <id>` | Taraflar teklifi inceleyebilir. Belirtilen alıcı kabul edebilir. |
| `/trade deny <id>`, `/trade cancel <id>` | Alıcı teklifi reddeder veya satıcı iptal eder. Teklifler 120 saniye geçerlidir. Satıcı aynı anda 32 açık teklif tutabilir. |
| `/nation tariff info`, `/nation tariff set <yüzde>`, `/nation tariff clear` | Lider ithalat vergisini %0–50 arasında, iki ondalık basamakla belirler. Varsayılan %0’dır. |
| `/nation embargo add <devlet>`, `remove <devlet>`, `list` | Lider diğer devlete ambargo koyar veya kaldırır. Tek tarafın kararı çift yönlü kayıtlı ticareti kapatır. Liste hem uygulanan hem alınan ambargoları gösterir. |
| `/nation trade stats`, `imports`, `exports` | Tamamlanan uluslararası işlemlerin sayısı, para koduna göre hacim ve gümrük geliri, işlem sayısına göre ilk beş ortak. İthalat ve ihracat görünümleri son 16 kaydı da gösterir. |

Gümrük yalnızca iki farklı devlet arasında uygulanır ve kesirli tutar bir üst tam birime yuvarlanır. Vatandaşlık veya oran değişince eski koşullarla ödeme yapılamaz. Alıcının normal envanterinde eşyanın tamamı için yer ve seçili parada toplam tutar bulunmalıdır. Teklif süresince mal satıcının elinde kalır. Kabul anında miktar, eşyanın NBT verileri ve Forge özellikleri yeniden kontrol edilir.

Gümrük ve ambargo `/trade` ile kaydedilen satışlara uygulanır. Yere atılan eşyalar, sandıklar ve başka modların aktarımları bu kapsamın dışındadır. Bir satış ekonomik faaliyet hacmine satış bedeli kadar, bir defa eklenir. İthalat ve ihracat hacimleri her para için kendi biriminde gösterilir.

## Ulusal paralar ve merkez bankası

v0.4.0 dünyasında var olan cüzdanlar, banka hesapları, vergi, bakım ve açık satış ilanları `TRY` cinsinden yüklenir. Referans paranın adı ve simgesi dünya ayarlarından okunur. Yeni devletlerin merkez bankası otomatik oluşur. Devlet lideri örneğin `/nation currency create Reichsmark RM DEM` ile resmî parayı tanımlar. Boşluk içeren adları ve ₺ gibi simgeleri çift tırnak içine alın. Kod 3–6 Latin harfinden oluşur ve kalıcıdır. Dağılan devletin parası listede † ile görünür. Eski bakiyelerle ödeme ve rezervli döviz işlemleri sürer.

| Komut | İşlem |
| --- | --- |
| `/nation currency list`, `/nation currency info` | Kayıtlı paralar ve devletin kullandığı para. |
| `/money balance [kod]`, `/money pay <oyuncu> <tutar> [kod]` | Cüzdan bakiyeleri ve belirtilen parayla ödeme. Eski ödeme komutu TRY kullanır. |
| `/town bank <kod>`, `/nation bank <kod>` | Kuruma ait seçili para bakiyesi. `bank deposit <tutar> [kod]`, `bank withdraw <tutar> [kod]` ve `bank history [kod]` aynı para seçimini destekler. |
| `/plot forsale <fiyat> [kod]`, `/quarter forsale <fiyat> [kod]` | Varsayılan olarak arazinin bağlı olduğu devletin o günkü resmî parasını kullanır. İlan kapatılana kadar parası sabittir. |
| `/nation centralbank issue <tutar>`, `/nation centralbank interest <yüzde>` | Lider kendi parasını devlet hazinesine basar ve %0–100 arasında politika faizi belirler. Günlük basım limiti varsayılan 10.000 birimdir. |
| `/nation economy`, `/nation centralbank info` | Arz, günlük enflasyon, başlangıç değeri 1 olan fiyat endeksi, TRY kuru ve politika faizi. Resmî para kurulmadan önce arz ve kur ortak TRY’ye aittir. |
| `/exchange rates`, `/exchange history <kod>` | Bir birim paranın TRY karşılığı, mevcut rezervler ve son 32 günlük kur kaydı. |
| `/exchange fund <kod> <tutar>` | Oyuncunun mevcut bakiyesinden ortak döviz rezervine karşılıksız ve kalıcı katkı. |
| `/exchange convert <kaynak> <hedef> <tutar>` | Alınan miktar, verilen miktar × kaynak kuru ÷ hedef kuru ile hesaplanır ve tam birime aşağı yuvarlanır. Sıfır çıktı, yetersiz fon veya dolu hedef hesapta işlem reddedilir. |

**Dövizi başlatmak için** bir lider önce para basabilir, ardından hazineden çekerek `/exchange fund DEM 500` ile rezerv sağlayabilir. TRY karşılığı satmak için ayrıca TRY rezervi gerekir. Her yeni para 1 TRY kuruyla başlar. Bir dönüşümde oyuncu ve havuzun her iki para bakiyesi aynı kayıt içinde güncellenir.

**Günlük model** UTC günü değiştiğinde bir kez çalışır. Arz, rezerv dahil tüm hesapların toplamıdır. Model, önceki kapanışa göre arz artışını, oyuncular arası ödemeleri ve ücretli mülk satışlarını kullanır. Aşağıdaki formüllerde 100 baz puan yüzde 1’dir. Her bölmede tam sayıya doğru kesilir.

- Arz büyümesi = 10.000 × arz farkı / en büyük(önceki arz, faaliyet tabanı), ±4.000 baz puanla sınırlı. Faaliyet = 10.000 × günlük işlem hacmi / en büyük(güncel arz, faaliyet tabanı), en fazla 2.000 baz puan.
- Günlük enflasyon = büyüme / 8 − faaliyet / 40 − politika faizi / 50, ±500 baz puanla sınırlı. Endeks bu oranla çarpılarak güncellenir. Politika faizi yalnızca bu hesapta kullanılır. Özel para oluşturmamış bir devlette yerel faaliyet, o devletin oyuncularının TRY ödemeleri ve alımlarıdır.
- Kur hareketi = TRY enflasyonu − ilgili para enflasyonu + talep etkisi. Talep etkisi, oyuncuların dövizde aldığı eksi sattığı birimlerin arza oranıdır. Bu oran ±4.000 baz puanda sınırlandırılıp sekize bölünür. Günlük kur değişimi varsayılan ±%3’tür. Kurlar ve endeksler altı ondalık basamakla saklanır.
- Dünya ayarları `dailyIssueLimit`, `dailyFxLimitBps`, `economicActivityBaseline` (varsayılan 1.000) ve `indexTaxesAndUpkeep` (varsayılan kapalı) değerleridir. Vergi veya bakım tutarı belirlenirken kurumun o günkü resmî parası ve bu paranın endeksi saklanır. Endeksleme açılırsa tahsilat, belirlenen tutar × güncel endeks / başlangıç endeksi üzerinden yapılır. Oyuncu bakiyesi enflasyon nedeniyle doğrudan değiştirilmez.

**Java API.** Eski `EconomyApi` çağrıları TRY kullanır. Altı bakiye ve işlem metodunun son parametresi `String currency` olan sürümleri kayıtlı para kodu kabul eder. `ParcelView.currency()` ilan fiyatının para kodunu verir.

## Belediye, plot ve alt parsel komutları

Başkan `/town deputy set <oyuncu>` ve `/town deputy remove` ile bir vatandaşını yardımcı atayabilir veya görevden alabilir. Başkan ve yardımcısı `/town invite`, `/town kick <oyuncu>`, `/town description set <metin>` ve `/town description clear` kullanabilir. Başkanın görev devri ve şehir dağıtma yetkileri kendisinde kalır. `/town info` yardımcıyı ve açıklamayı gösterir.

Her plot bir doğrulanmış şehir chunk’ıdır. Her quarter tek plot içindeki bir veya daha fazla kapalı blok hacminden oluşur. Daire oluşturmak için şu sırayı izleyin:

1. Başkan veya seviye 2 sunucu yöneticisi olarak plotta `/quarter wand` alın. İlk köşeye sol, ikinci köşeye sağ tıklayın. Alternatif olarak köşelerde durup `/quarter pos1` ve `/quarter pos2` kullanın.
2. Aynı plotta `/quarter create Zemin Kat` çalıştırın. Dairenin içinde durup `/quarter set owner <oyuncu>` kullanın.
3. Üst kat için aynı işlemi farklı Y aralığında tekrarlayın. Her iki köşe dahildir. Birinci daire 64–67 yüksekliğini kaplıyorsa ikinci daire 68’den başlayabilir.
4. Başka bir hacim seçtikten sonra hedef dairenin içine dönüp `/quarter addselection` kullanın. `/quarter replace <parça numarası>` bir hacmi değiştirir. `/quarter merge <kaynak daire>` kaynak hacimlerini içinde bulunduğunuz daireye ekler. Hedefin sahibi ve izinleri geçerli olur. `/quarter delete` daireyi kaldırır.

| Komut | Kullanım |
| --- | --- |
| `/plot info`, `/quarter info` | Ad, tür, UUID, sahip, teklif, grup, açıklama, ayarlanmış izinler ve hacim sayısı. |
| `set name <ad>`, `set type <tür>`, `set owner <oyuncu>` | İki komut kökünde de geçerlidir. Tür ve tahsis başkana veya sunucu yöneticisine aittir. |
| `forsale <fiyat>`, `notforsale`, `claim`, `unclaim`, `evict` | Sahip veya yönetici teklif verebilir. Sıfır fiyatla tahsis yapılır. Ücretli alımda para özel mülkün sahibine veya belediye mülkü için şehir bankasına aktarılır. Tahsis değişiminde kişisel güven ve izinler sıfırlanır. |
| `trust add/remove <oyuncu>`, `perm <eylem> <grup> true/false` | Eylemler `build`, `destroy`, `interact`, `item-use`. Gruplar `trusted`, `citizen`, `outsider`. |
| `/plot group create/join/delete <ad>`, `/plot group leave` | Belediye yöneticisi grubu kurar ve plotları ekler. Gruptaki bir plotta verilen `/plot perm` tüm üyelerin aynı ayarını günceller. |
| `/quarter set color <RRGGBB>`, `/quarter set description <metin>`, `/quarter show` | Ad ve açıklamayı kişiselleştirir, sınırları seçilen renkte oyuncuya gösterir. |

**Hapishane.** Başkan bir şehir plotunda durup `/plot set type jail` çalıştırır. Durduğu nokta hücre olur ve `/town jail setspawn` ile değiştirilebilir. Birden fazla hapishane varsa mahkûm en boş olana gider. Mahkûm plottan çıkarsa hücreye geri alınır, yalnızca sohbeti kullanabilir ve hasar almaz. Ceza bitince şehir spawn noktasına bırakılır. Hapishane kaldırılırsa mahkûm şehrin başka hapishanesine taşınır, yoksa serbest kalır. Sunucu yöneticileri hapse atılamaz; `/hnc admin jail list` ve `/hnc admin jail release <oyuncu>` konsoldan da çalışır.

Ayarlar `historical_nations-server.toml` içindeki `[justice]` bölümündedir: `maxSentenceMinutes` (1440), `offlineTimeCounts` (true: süre çevrimdışıyken ve sunucu kapalıyken de işler; false: yalnızca oyunda geçen süre sayılır), `enforceOutlawsInActiveWar` (false: aktif savaşta düşman kanun kaçakları şehre girebilir).

**Erişim sırası.** OPAC erişimi üst sınırdır. Belediye mülkünde yönetici, tahsisli mülkte sahibi normal kullanım hakkına sahiptir. Quarter içinde quarter kuralları, dışında plot kuralları uygulanır. Güvenilen oyuncu, vatandaş ve yabancı için açık kurallar türün varsayılanından önce değerlendirilir. Plot grubunun kuralı aynı eylem ve grup için yerel ayarın önüne geçer. Başkan ve sunucu yöneticisi tahsisi değiştirebilir. Şehirden ayrılmak veya çıkarılmak, elde tutulan kişisel tahsisleri ve güven ilişkilerini kaldırır.

| Tür | Kullanım kuralı |
| --- | --- |
| Residential, apartment | Tahsisli mülkte inşa sahibine ve güvenilenlere ayrılır. Tahsissiz apartman dairesini belediye yönetir. |
| Commercial / shop | OPAC erişimi olan ziyaretçiler varsayılan olarak dükkân kapılarını ve düğmelerini kullanabilir. |
| Farm, wilderness / wilds | İnşa ve yıkım çiftlikte tanımlı ekinlere ve tarım bloklarına, wilds alanında kütük, yaprak, fidan ve çiçeklere sınırlıdır. |
| Industrial, public | Sanayi plotunda vatandaşlar varsayılan olarak etkileşim ve eşya kullanımı yapabilir. Public plotta blok etkileşimi ziyaretçilere de açıktır. |
| Embassy | Başka şehir vatandaşına tahsis ve güven verilebilir. Yabancıya ayrıca OPAC erişimi gerekir. |
| Inn, station | Handa ziyaretçilerin yatak etkileşimi, istasyonda vatandaşların etkileşimi ve ray üzerinde eşya kullanımı desteklenir. |
| Arena | Arena sınırını geçen oyuncu saldırıları engellenir. İçeride sunucunun ve OPAC’nin PvP kuralları geçerlidir. |
| Bank, jail | Bankada vatandaşlar ender sandığı kullanabilir. Cezaevi belediye mülkü olarak kalır. Cezalandırma ve hapis süreleri bu sürümün kapsamı dışındadır. |

Dünya sunucu ayarlarında `maxQuartersPerTown` (128), `maxCuboidsPerQuarter` (16), `maxCuboidVolume` (16.384 blok) ve `quarterEntryMessages` bulunur. Kotalar yeni seçimlere uygulanır. Claim kaybında mülkler temizlenir. OPAC’nin chunk erişim arayüzü Y koordinatını taşımadığı için tek bir daireye giren yabancıya yeni bir chunk izni verilmez. Forge katmanı oyuncu işlemini hedef blokta durdurabilir. Patlamalarda korunan bloklar listeden çıkarılır. Piston, vanilla sıvı akışı ve vanilla hopper giriş/çıkışı parsel sınırında kontrol edilir. Forge olaylarını ve vanilla aktarım yollarını atlayan modlu borular, makineler ve doğrudan dünya değişiklikleri ayrıca mod bazında entegrasyon gerektirir.

Davranışları incelenen sürümler için [Towny](https://github.com/TownyAdvanced/Towny/tree/7492ae6c5d4ddfb590fc298ba9fd5a4acbe7c2be), [Quarters](https://github.com/jwkerr/Quarters/tree/fbf604272e9077477f8cd13729d5b5df38764dfc) ve [OPAC](https://github.com/thexaero/open-parties-and-claims/tree/fd12115e97af9642005742da9586939e9803a327) kaynaklarına bakın.

## Kalıcı veri ve Java API

`Parcels.plot(server, dimension, blockPos)` ve `Parcels.quarter(...)` canlı OPAC bağını doğrular ve salt okunur `Optional<ParcelView>` döndürür. UUID, konum, sahip, fiyat, grup, güvenilenler, ayarlanmış izinler ve hacimler anlık görüntüde yer alır. Historical Documents mevcut liderlik ve vatandaşlık çağrılarını kullanabilir.

Dünya kaydının `data/historical_nations.dat` dosyasını Forge/Minecraft `SavedData` yönetir. Tüm boyutlar Overworld üzerinden aynı kayda erişir. Oyuncu, şehir ve devletler UUID ile tanımlanır. Devlet vatandaşlığı oyuncunun şehrinin güncel devletinden hesaplanır. Claim kayıtları OPAC'de tutulur.

Diğer modlar mantıksal sunucu iş parçacığında `HistoricalNationsApi.get(server)` kullanabilir. Tekil sorgular `Optional`, liste sorguları salt okunur anlık sonuç döndürür.

```java
import dev.zeorez.historicalnations.api.HistoricalNationsApi;

// Örneğin bir pasaport komutunun sunucu tarafındaki işleyicisinde
var api = HistoricalNationsApi.get(server);
var town = api.getPlayerTown(playerId);
var nation = api.getPlayerNation(playerId);
boolean leader = api.isNationLeader(playerId);
```

API ayrıca `getTownById`, `getNationById`, `isTownMayor`, `getNationTowns` ve `isPlayerCitizenOfNation` sorgularını sunar. İsteğe bağlı entegrasyonda tüketici mod, API başvurularını ayrı bir sınıfta tutabilir ve bu sınıfı yalnızca `ModList.get().isLoaded("historical_nations")` doğruysa çağırabilir.

## OPAC entegrasyonu ve sınırlar

**Sahiplik ve kotalar.** OPAC'deki fiziksel sahip başkanın gerçek oyuncu UUID'sidir. OPAC'nin party modunda da claim, party sahibinin hesabına yazılır. Sunucu ve süresi dolmuş claim'ler için OPAC'nin özel kimlikleri vardır. Şehir kurmak bunlardan hiçbirini kullanmaz. İlk şehir claim'i için başkanın boş bir OPAC alt profil hakkı gerekir. HNC, şehir UUID'sinden türettiği `hn_` ön ekli profili kullanır. Başkanın kişisel claim'leriyle şehir claim'leri aynı OPAC kotasına sayılır. Dünya klasöründe `serverconfig/historical_nations-server.toml` içindeki `maxChunksPerTown` ayrıca şehir kotasını belirler (varsayılan 64).

**Koruma ve vatandaşlık.** Normal oyuncu izin kontrolü ile OPAC'nin zorlamasız `tryToClaim` ve `tryToUnclaim` çağrıları geçerlidir. Alınmış chunk'ları dönüştürmek için önce mevcut sahip OPAC üzerinden bırakmalıdır. Bir şehre katılan oyuncu, doğrulanmış şehir chunk'larında OPAC'nin erişim eklentisi üzerinden inşa hakkı kazanır. Ayrıldığında bu hak biter. OPAC'nin ayrıca tanıdığı kişisel izinler, yönetici yetkisi ve koruma ayarları geçerlidir. Başkan şehir profilinin korumasını açık tutmalıdır. OPAC birincil party üyeliğini kendi yönetir. HNC şehirler için party kurmadığından davet kabulü mevcut party üyelikleriyle çakışmaz. Devlet liderliği ayrıca inşa hakkı vermez.

**Başkan devri ve şehir dağıtma.** OPAC 0.33.0 çok sayıda claim'i yeni başkana tek işlemde, iki oyuncunun kotalarını ve kişisel claim'lerini koruyarak aktaramıyor. Bu nedenle önce şehrin arazilerini bırakın, sonra başkanlığı devredin. Şehri dağıtırken HNC yalnızca doğrulanmış şehir arazilerini bırakır. Başka boyut, mesafe veya anchor kısıtlaması temizliği durdurursa şehir varlığını sürdürür. İlgili konuma gidip kalan arazileri bırakabilir ve komutu yeniden çalıştırabilirsiniz. OPAC alt profili kişisel kullanım ihtimali nedeniyle otomatik silinmez. Devlete katılma, ayrılma ve devletin dağılması şehir arazilerini etkilemez.

**Kayıt ve kurtarma.** Her ilişki boyut, chunk X/Z, şehir UUID'si, sahip UUID'si ve OPAC alt profil indeksini taşır. Başlangıçta ve kullanım sırasında canlı OPAC kaydı ile profil karşılaştırılır. OPAC üzerinden kaldırılan veya sahipliği değişen claim'in şehir bağı temizlenir. Kesinti sonrası yalnızca OPAC'de kalan claim kişisel kalır. Yalnızca HNC'de kalan bağlantı kaldırılır. Yedekten geri yüklerken tüm dünya klasörünü aynı tarihten alın.

Gradle, Mojang mappings için OPAC'nin resmî `:dev` paketini ve MixinGradle kullanır. Sunucuya normal OPAC paketi kurulur. [İncelenen 1.20 kaynak sürümü](https://github.com/thexaero/open-parties-and-claims/tree/fd12115e97af9642005742da9586939e9803a327) · [OPAC API belgeleri](https://thexaero.github.io/open-parties-and-claims/javadoc/) · [Forge SavedData](https://docs.minecraftforge.net/en/1.20.1/datastorage/saveddata/)

## Siyasi Dünya Haritası (Political World Map · v9.0.0)

Oyuncular oyun içinde **`M`** tuşuyla (Kontroller menüsünden değiştirilebilir) veya **`/map`** komutuyla tam ekran **Political World Map** arayüzünü açabilir:

- **6 Görsel Katman:** Arazi (Terrain), Siyasi Renkler (Political), Kalın Devlet Sınırları (Nation Borders), İnce Kasaba Sınırları ve yakın görünümde `16×16` chunk ızgarası (Town Borders), Zoom uyarlamalı yerleşim/başkent etiketleri (Settlement Labels) ve Oyuncu Konumu (Player Location).
- **Sağ Tık Kasaba Kartı ve v8.0.0 Entegrasyonu:** Doğrulanmış bir kasaba arazisine sağ tıklandığında devlet başlığı, belediye başkanı, nüfus, chunk sayısı ve durum bilgisi açılır. **`KASABAYI GÖR` (`VIEW TOWN`)** butonu mevcut v8.0.0 kasaba ekranını, üstteki devlet başlığı veya haritadaki devlet etiketi ise devlet ekranını açar. Kasaba ve Devlet ekranlarındaki **`Haritada Göster` (`VIEW ON MAP`)** butonları ile rehber satırlarındaki `⌖` simgesi haritada ilgili konuma odaklanır.
- **Arama ve Siyasi Komutlar:** Harita üst çubuğundan kasaba adı, devlet adı (tüm eksklav bölgeleri vurgulanır) veya `7773 -8037` biçiminde Minecraft `X Z` koordinatı aranabilir. Liderler `/nation color <#RRGGBB>`, `/nation setcapital <kasaba>`, `/nation rename <ad>` komutlarıyla siyasi haritayı canlı güncelleyebilir.

### 1:500 Gerçek Dünya Haritası ve Tile Kurulumu

1. **Minecraft 1.20.1 Uyumluluğu:** [earth.motfe.net/map-downloads](https://earth.motfe.net/map-downloads/) katalogundaki **1.19.3 (73.728 × 36.864 blok, 1:500)** sürümü Minecraft 1.20.1 Anvil formatıyla doğrudan uyumludur (`DataVersion <= 3465`). **1.21.4+ / 26.3+ Diamond Edition** paketleri 1.20.1 ile uyumlu **değildir** (`AnvilTileGenerator` `DataVersion > 3465` olan uyumsuz chunk'ları otomatik reddeder).
2. **Disk ve Dizin Yapısı (Büyük dosyalar için önerilen `D:` diski düzeni):**
   - İndirilen arşivler: `D:\HeartsOfSteel\Downloads`
   - Çıkartılmış dünya klasörü (`region/*.mca`): `D:\HeartsOfSteel\WorldMap`
   - Üretilen harita tile piramidi (`z0`..`z7` + `calibration.json`): `D:\HeartsOfSteel\MapTiles`
   - Geçici işleme dizini: `D:\HeartsOfSteel\Temp`
   - İstemci önbelleği (`<MapId>` bazlı yalıtımlı): `D:\HeartsOfSteel\Cache`
3. **Ön İşleme ile Harita Tile Üretimi (Sunucu Açmadan CLI veya Arka Plan Komutu):**
   - **Sunucu kapalıyken (önerilen):**
     ```powershell
     java "-Djava.io.tmpdir=D:\HeartsOfSteel\Temp" -Xmx4G -cp "build\libs\historical_nations-9.0.0.jar;<minecraft_ve_kutuphane_classpath>" dev.zeorez.historicalnations.map.AnvilTileGenerator "D:\HeartsOfSteel\WorldMap\region" "D:\HeartsOfSteel\MapTiles" "minecraft:overworld"
     ```
   - **Sunucu çalışırken (ana tick döngüsünü yormadan arka plan iş parçacığında):** Seviye 2 operatör olarak `/map admin render` (veya `/map admin render <bölgeYarıçapı>`) çalıştırın, durumu `/map admin status` ile izleyin.
4. **Sunucu Ayarları (`serverconfig/historical_nations-server.toml`):** `[politicalMap]`, `[earthMap]` (`scale = 500`, `minBlockX = -36864`, `maxBlockX = 36863`, `minBlockZ = -18432`, `maxBlockZ = 18431`, `blocksPerDegree = 204.8`, `tileDirectory = "D:/HeartsOfSteel/MapTiles"`) ve `[mapPerformance]` bölümlerinden özelleştirilebilir. Oyuncular tüm dünyayı indirmek zorunda değildir; yalnızca ekranda görünen tile'lar sunucudan akış (streaming) yoluyla yüklenir ve önbelleğe alınır.

## Test

`gradlew build` dağıtım JAR'ını üretir. Komut, çok oyunculu yetki, claim ve yeniden başlatma senaryoları ayrı bir test modülüyle **gerçek Forge dedicated server** üzerinde çalıştırılır. Test JAR'ı yalnızca geçici test sunucusu içindir. [Testleri yeniden çalıştırma](src/integration/README.md)

## Yol haritası

- **Sonraki sürümler.** Pasaport ve belge modları salt okunur vatandaşlık API'sine bağlanabilir. Seçimler ve diplomasi sonraki sürümlerin kapsamındadır.

## Lisans

Historical Nations Core, depodaki [GNU GPLv3 lisansı](LICENSE) altında dağıtılır. Open Parties and Claims, Xaero96'nın [LGPL-3.0-only lisanslı ayrı projesidir](https://github.com/thexaero/open-parties-and-claims/tree/fd12115e97af9642005742da9586939e9803a327).

### Living Nations development build

The Population tab in town and nation dossiers separates player and NPC population. In the political map, Population shows town totals and the town card includes registered housing and population per claimed chunk. Citizens keep their home town when crossing a border.

For a trial town, use a residential plot or apartment Quarter. Look at a bed and run `/plot housing register` or `/quarter housing register` as its owner (the mayor for municipal land). Use the corresponding `revoke` command to withdraw a designation. A mayor can look at a chest or barrel and use `/town food register`. Stock it with items from the `historical_nations:municipal_food` tag. Stand at a safe arrival point and run `/town immigration setspawn`. A meeting point can be designated on public land with `/town gathering set`.

The server configuration `historical_nations-population.toml` controls the online immigration interval (720 minutes), batch size (2), town/server quotas, hourly adult/child consumption, food unit overrides, breeding cooldown and maturation. Tagged food uses vanilla nutrition unless an item override is set. Unloaded warehouses do not supply food until loaded. Administrators can inspect an existing villager using `/hnpopulation migrate preview <entity>` and register it using `register` in place of `preview`. The server checks housing and quotas again at registration.

### Workforce integration (14.1.0-alpha.2)

Tested with Workers 2.1.0, Recruits 1.15.2, Forge 47.4.28 and Java 17. Install the same HNC build on clients and server because the panel protocol changed. Workers and Recruits remain separate downloads.

Use the native noble trader's Workers hiring screen with a registered adult citizen nearby. Stand with the citizen in an owned parcel or Quarter in their home town. The mayor can hire on municipal property. The native payment, group and unit limits apply. The transfer retains citizen identity, home, town, name, arrival date and carried items. Failed insertion or payment retains the villager.

Open the town or nation Workforce tab, or run `/town workforce gui`. Search for the worker's name or profession to see employment, workplace, date and status. Employers can pause, resume, reassign and dismiss nearby workers. Reassignment uses the parcel containing the employer and worker. Dismissal keeps the native worker and their items. Native re-hiring creates a new employment record. Original Workers screens still configure tools, inventories, tasks and work areas.

For food delivery, register and stock a municipal barrel using `/town food register`. Keep the worker within four blocks of its centre and the employer nearby. Select the worker's Donate action and confirm to transfer up to one stack of eligible food. This is an explicit donation of real inventory. Warehouse capacity, ownership, shop exclusions and distance are checked on the server. Native storage operates within the assigned parcel. Double chests are excluded from worker storage access in this preview.

Mining and farming hooks check the target parcel, active employment and HNC permissions. Crop harvests use employer attribution for OPaC. Native storage transfers recheck cached targets. This alpha has dedicated fixture coverage for hiring, crop breaking, item conservation, dismissal, re-hiring and persistence. Live client layout, every profession's full work cycle and every third-party automation path still require acceptance testing.

### Military Command (14.2.0)

Requires Villager Recruits 1.15.2 (and optionally Workers 2.1.0) on both server and clients; both remain separate downloads. Without Recruits the module stays inactive and the rest of HNC works unchanged.

Open Military Command with `/military`, the **Military** button in your own nation's dossier (`/n info`), the optional keybinding, or by clicking the manpower indicator while chat is open. `/manpower` prints a one-line summary. Sneak and use an empty hand on one of your nation's registered citizens to open Recruitment with that person selected.

- **Overview** — current conscription law, available manpower and the full calculation: adults, children, civilians, employed workers, active soldiers, quota, recruitments in progress, eligible civilians, casualties.
- **Recruitment** — choose a military class from the installed Recruits registry, see the native cost, search the citizens of your towns and recruit an eligible adult. The citizen keeps their identity, home town and belongings. Children, employed workers and unloaded citizens are listed with the reason they cannot enlist.
- **Army** — national soldiers with class, commander, status and home town. Discharge returns the same person as a civilian; Take command transfers native control to you; Open Army Controls opens the native Recruits command screen for formations, groups and orders. The head of state, Prime Minister and Defence Minister can appoint commanders.
- **Laws** — the seven conscription laws with their original icons. With a parliament the selected law is submitted as a bill; without one the head of state enacts it directly.

Manpower = floor(adult NPC citizens × law percentage / 100) − active soldiers − recruitments in progress, limited by the number of eligible civilians. Players are never counted.

Independent Recruits factions, their diplomacy, treaties, embargoes and claims are disabled: nationality, alliances and wars come from HNC. Soldiers do not attack their own nation, allies, neutral nations or stateless players, and only fight enemies during an active HNC war. Server configuration: `historical_nations-military.toml`. Administrators: `/hnc admin military status|audit|setlaw|migration preview|migration apply`.
