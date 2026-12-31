package dev.zeorez.historicalnations.rtp;

import net.minecraftforge.common.ForgeConfigSpec;

public final class RtpConfig {
    private static final ForgeConfigSpec.Builder B=new ForgeConfigSpec.Builder();
    static final ForgeConfigSpec.IntValue COOLDOWN=B.comment("Başarılı yolculuktan sonra bekleme süresi.")
            .defineInRange("cooldownSeconds",900,0,604800);
    static final ForgeConfigSpec.IntValue DELAY=B.comment("Işınlanma öncesi bekleme süresi.")
            .defineInRange("delaySeconds",5,0,120);
    static final ForgeConfigSpec.BooleanValue MOVE=B.comment("Hareket edince işlemi iptal et.")
            .define("cancelOnMovement",true);
    static final ForgeConfigSpec.BooleanValue WAR=B.comment("Savaşa katılan ülke ve kasabaların üyelerini engelle.")
            .define("restrictDuringWar",true);
    static final ForgeConfigSpec.IntValue ATTEMPTS=B.comment("İstek başına en fazla kaç bölge denenecek?")
            .defineInRange("maxAttempts",32,1,96);
    static final ForgeConfigSpec.IntValue TIMEOUT=B.comment("Arama zaman sınırı. İlk bekleme süresi hariçtir.")
            .defineInRange("searchSeconds",30,5,90);
    public static final ForgeConfigSpec SPEC=B.build();
}
