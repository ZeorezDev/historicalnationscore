package dev.zeorez.historicalnations.population;

import net.minecraftforge.common.ForgeConfigSpec;
final class PopulationConfig {
    private static final ForgeConfigSpec.Builder B = new ForgeConfigSpec.Builder();
    static final ForgeConfigSpec.IntValue INTERVAL=B.defineInRange("immigrationMinutes",720,1,525600);
    static final ForgeConfigSpec.IntValue BATCH=B.defineInRange("immigrantsPerBatch",2,1,64);
    static final ForgeConfigSpec.IntValue TOWN_LIMIT=B.defineInRange("townLimit",512,1,100000);
    static final ForgeConfigSpec.IntValue SERVER_LIMIT=B.defineInRange("serverLimit",10000,1,1000000);
    static final ForgeConfigSpec.DoubleValue ADULT=B.defineInRange("adultUnitsPerHour",1.0,0.01,100.0);
    static final ForgeConfigSpec.DoubleValue CHILD=B.defineInRange("childUnitsPerHour",0.5,0.01,100.0);
    static final ForgeConfigSpec.IntValue BREED=B.defineInRange("parentCooldownMinutes",60,1,10080);
    static final ForgeConfigSpec.IntValue MATURATION=B.defineInRange("childMaturationTicks",24000,20,1000000);
    static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> FOOD_VALUES =
            B.defineListAllowEmpty(java.util.List.of("foodUnitOverrides"), java.util.List.of("minecraft:bread=5"), raw->{
                if(!(raw instanceof String entry)) return false;
                String[] pair=entry.split("=",-1);
                if(pair.length!=2 || net.minecraft.resources.ResourceLocation.tryParse(pair[0])==null) return false;
                try { int n=Integer.parseInt(pair[1]); return n>0 && n<=10000; }
                catch(NumberFormatException invalid) { return false; }
            });
    static int foodUnits(net.minecraft.world.item.ItemStack stack) {
        String key=net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem())+"=";
        for(String entry:FOOD_VALUES.get()) if(entry.startsWith(key)) return Integer.parseInt(entry.substring(key.length()));
        var food=stack.getFoodProperties(null);
        return food==null?0:food.getNutrition();
    }
    public static final ForgeConfigSpec SPEC=B.build();
}
