package com.watt.item;

import java.util.function.Function;

import com.watt.item.custom.OceanHeartItem;
import com.watt.item.custom.SolarLampItem;
import com.watt.item.custom.TerraCoreItem;
import com.watt.item.custom.TheBreathItem;
import com.watt.item.custom.MahabhutaItem;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Unit;


public class ModItems {
    public static final Item TERRA_CORE = register(ModItemIds.TERRA_CORE, TerraCoreItem::new,
        new Item.Properties().sword(ToolMaterial.NETHERITE, 4.0F, -2.6F).component(DataComponents.UNBREAKABLE, Unit.INSTANCE));
    public static final Item OCEAN_HEART = register(ModItemIds.OCEAN_HEART, OceanHeartItem::new,
        new Item.Properties().sword(ToolMaterial.NETHERITE, 3.0F, -2.4F).component(DataComponents.UNBREAKABLE, Unit.INSTANCE));
    public static final Item THE_BREATH = register(ModItemIds.THE_BREATH, TheBreathItem::new,
        new Item.Properties().sword(ToolMaterial.DIAMOND, 3.0F, -2.0F).component(DataComponents.UNBREAKABLE, Unit.INSTANCE));
    public static final Item SOLAR_LAMP = register(ModItemIds.SOLAR_LAMP, SolarLampItem::new,
        new Item.Properties().sword(ToolMaterial.NETHERITE, 3.5F, -2.4F).component(DataComponents.UNBREAKABLE, Unit.INSTANCE));
    public static final Item MAHABHUTA = register(ModItemIds.MAHABHUTA, MahabhutaItem::new,
        new Item.Properties().sword(ToolMaterial.NETHERITE, 5.0F, -2.2F).component(DataComponents.UNBREAKABLE, Unit.INSTANCE));

    public static Item register(ResourceKey<Item> itemKey, Function<Item.Properties, Item> itemFactory, Item.Properties settings) {
        Item item = itemFactory.apply(settings.setId(itemKey));
        Registry.register(BuiltInRegistries.ITEM, itemKey, item);
        return item;
    }

    public static void initialize() {
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.COMBAT).register(tab -> {
            tab.accept(TERRA_CORE);
            tab.accept(OCEAN_HEART);
            tab.accept(THE_BREATH);
            tab.accept(SOLAR_LAMP);
            tab.accept(MAHABHUTA);
        });
    }
}