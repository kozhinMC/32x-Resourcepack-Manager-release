package com.stylized_resourcepack_manager.resourcepack_manager_k;


import com.stylized_resourcepack_manager.resourcepack_manager_k.configs.BlackListsConfigs;
import com.stylized_resourcepack_manager.resourcepack_manager_k.configs.ModOverrideConfigManager;
import com.stylized_resourcepack_manager.resourcepack_manager_k.configs.ResourceManagerConfigK;
import net.minecraft.resources.ResourceLocation;

import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.annotation.Nonnull;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class DynamicResourcePack implements PackResources{

    private final PackResources underlyingPack;
    private static Set<String> used_assets_set;
    private final Set<ResourceLocation> allowedResourcesCache = new HashSet<>();

    public DynamicResourcePack(File targetPackFile, Set<String> allKnownPaths1 ) {
        // We initialize a standard FilePackResources which knows how to read from a ZIP.
        // This is our connection to the actual assets on disk.
        this.underlyingPack = new FilePackResources(targetPackFile);
        used_assets_set = allKnownPaths1;
        for (String s : used_assets_set) {
            String[] parts = s.split("/", 3);
            if (parts.length <3)continue;
            String namespace1 = parts[1];
            String path1 = parts[2];
            ResourceLocation location = ResourceLocation.tryBuild(namespace1, path1);
            if(location==null)continue;
            if (shouldProvideResource(s))allowedResourcesCache.add(location);
        }
    }

    public static void clearCachedPathData(){
        if (used_assets_set !=null) {
            used_assets_set.clear();
            used_assets_set = null;
        }
    }

    @Override
    public @Nullable InputStream getRootResource(@NotNull String s) throws IOException {
        return null;
    }

    @Override
    public @NotNull InputStream getResource(@NotNull PackType packType, @NotNull ResourceLocation resourceLocation) throws IOException {
        return this.underlyingPack.getResource(packType, resourceLocation);
    }

    @Nonnull
    @Override
    public @NotNull Collection<ResourceLocation> getResources(@Nonnull PackType type, @Nonnull String namespace, @Nonnull String path, @Nonnull Predicate<ResourceLocation> filter) {
        return allowedResourcesCache.stream().filter(filter).collect(Collectors.toList());
    }

    @Override
    public boolean hasResource(@NotNull PackType packType, @NotNull ResourceLocation resourceLocation) {
//        ResourceManagerK.SendToLoggerInfo(resourceLocation.toString(),ChatFormatting.RED);
        return allowedResourcesCache.contains(resourceLocation);
    }

    private boolean shouldProvideResource(String resourcePath) {
        //String resourcePath = "assets/" + resourcePath1.getNamespace() + "/" + resourcePath1.getPath();
        //if the file isn't in our scanned list, we definitely don't have it. False = no True = Yes
        if (used_assets_set ==null||!used_assets_set.contains(resourcePath)) {
            return false;
        }

        if (!ResourceManagerConfigK.SHOULD_BLACK_LIST_TEXTURES_BE_RENDERED.get()) {
            if (BlackListsConfigs.ITEM_BLACK_LIST != null && BlackListsConfigs.ITEM_BLACK_LIST.contains(resourcePath)) {
                return false;
            }
            if (BlackListsConfigs.BLOCK_BLACK_LIST != null && BlackListsConfigs.BLOCK_BLACK_LIST.contains(resourcePath)) {
                return false;
            }
            if (BlackListsConfigs.PARTICLE_BLACK_LIST != null && BlackListsConfigs.PARTICLE_BLACK_LIST.contains(resourcePath)) {
                return false;
            }
        }

        if (resourcePath.contains("/textures/block/")) {
//            PackManager.LOGGER.info("Resource Overridden: Type:-"+ resourcePath);
             if(!ResourceManagerConfigK.ENABLE_BLOCK_TEXTURE_OVERRIDE.get()) return false;
        }
        if (resourcePath.contains("/textures/item/")) {
//            PackManager.LOGGER.info("Resource Overridden: Type:-"+ resourcePath);
            if(!ResourceManagerConfigK.ENABLE_ITEM_TEXTURE_OVERRIDE.get())return false;
        }
        if (resourcePath.contains("/textures/particle/")) {
//            PackManager.LOGGER.info("Resource Overridden: Type:-"+ resourcePath);
            if(!ResourceManagerConfigK.ENABLE_PARTICLE_TEXTURE_OVERRIDE.get())return false;
        }
        if (resourcePath.contains("/textures/painting/")) {
//            PackManager.LOGGER.info("Resource Overridden: Type:-"+ resourcePath);
            if(!ResourceManagerConfigK.ENABLE_PAINTING_TEXTURE_OVERRIDE.get())return false;
        }

        return ModOverrideConfigManager.shouldProvideModResource(resourcePath);
    }

    @Override
    public @NotNull Set<String> getNamespaces(@NotNull PackType type) {
        return this.underlyingPack.getNamespaces(type);
    }

    @Nullable
    @Override
    public <T> T getMetadataSection(@NotNull MetadataSectionSerializer<T> deserializer) throws IOException {
        return this.underlyingPack.getMetadataSection(deserializer);
    }

    @Override
    public @NotNull String getName() {
        return "32x_Stylized_Mods_Resources_Configurable";
    }

    @Override
    public void close() {
        this.underlyingPack.close();
    }

    @Override
    public boolean isHidden() {
        return PackResources.super.isHidden();
    }
}
