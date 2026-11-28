package com.realdisasters;

import com.realdisasters.entity.DisasterEntity;
import com.realdisasters.item.DisasterControllerItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod(RealDisastersMod.MOD_ID)
public class RealDisastersMod {
    public static final String MOD_ID = "realdisasters";

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MOD_ID);

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MOD_ID);

    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    public static final RegistryObject<Item> DISASTER_CONTROLLER = ITEMS.register(
            "disaster_controller",
            () -> new DisasterControllerItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC))
    );

    public static final RegistryObject<EntityType<DisasterEntity>> DISASTER_ENTITY = ENTITY_TYPES.register(
            "disaster",
            () -> EntityType.Builder.<DisasterEntity>of(DisasterEntity::new, MobCategory.MISC)
                    .sized(2.0F, 2.0F)
                    .clientTrackingRange(256)
                    .updateInterval(2)
                    .fireImmune()
                    .build("disaster")
    );

    public static final RegistryObject<CreativeModeTab> DISASTERS_TAB = CREATIVE_TABS.register(
            "disasters_tab",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.realdisasters"))
                    .icon(() -> new ItemStack(DISASTER_CONTROLLER.get()))
                    .displayItems((params, output) -> output.accept(DISASTER_CONTROLLER.get()))
                    .build()
    );

    public RealDisastersMod() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        ITEMS.register(modEventBus);
        ENTITY_TYPES.register(modEventBus);
        CREATIVE_TABS.register(modEventBus);
        modEventBus.addListener(this::addCreative);
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(DISASTER_CONTROLLER.get());
        }
    }

    public enum DisasterType {
        TORNADO("Tornado EF5 (Supercélula)", ChatFormatting.AQUA, 1800),
        METEOR("Meteoro 3D (Impacto Orbital)", ChatFormatting.GOLD, 420),
        TSUNAMI("Tsunami Gigante (Megatsunami)", ChatFormatting.BLUE, 460),
        EARTHQUAKE("Terremoto Magnitude 9.0", ChatFormatting.YELLOW, 440),
        VOLCANO("Erupção Vulcânica Pliniana", ChatFormatting.RED, 900),
        CLEAR("Parar Todos os Desastres", ChatFormatting.GREEN, 0);

        private final String displayName;
        private final ChatFormatting color;
        private final int defaultDuration;

        DisasterType(String displayName, ChatFormatting color, int defaultDuration) {
            this.displayName = displayName;
            this.color = color;
            this.defaultDuration = defaultDuration;
        }

        public String getDisplayName() {
            return displayName;
        }

        public ChatFormatting getColor() {
            return color;
        }

        public int getDefaultDuration() {
            return defaultDuration;
        }

        public static DisasterType byId(int id) {
            DisasterType[] values = values();
            if (id < 0 || id >= values.length) {
                return TORNADO;
            }
            return values[id];
        }
    }
}
