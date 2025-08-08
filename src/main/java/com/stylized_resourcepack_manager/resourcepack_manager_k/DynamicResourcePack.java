package com.stylized_resourcepack_manager.resourcepack_manager_k;


import com.stylized_resourcepack_manager.resourcepack_manager_k.cache_tables.PackManagerCache;
import com.stylized_resourcepack_manager.resourcepack_manager_k.configs.BlackListsConfigs;
import com.stylized_resourcepack_manager.resourcepack_manager_k.configs.ModOverrideConfigManager;
import com.stylized_resourcepack_manager.resourcepack_manager_k.configs.ResourceManagerConfigK;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.resources.IoSupplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;

public class DynamicResourcePack implements PackResources{

    // This is a direct handle to the real ZIP file. It will do the actual reading.
    private final PackResources underlyingPack;
    private static Set<String> used_assets_set;
    private static Map<String, ArrayList<String>> directoryCache;

    public DynamicResourcePack(File targetPackFile, Set<String> allKnownPaths1 ) {
        this.underlyingPack = new FilePackResources(targetPackFile.getName(), targetPackFile, true);
        used_assets_set = allKnownPaths1;
        listResourcesFromZip();
    }

    public static void clearCachedPathData(){
        if (used_assets_set !=null) {
            used_assets_set.clear();
            used_assets_set = null;
        }
        if (directoryCache!=null){
            directoryCache.clear();
            directoryCache = null;
        }
    }

    @Nullable
    @Override
    public IoSupplier<InputStream> getRootResource(String @NotNull ... p_252049_) {
        return null;
    }

    /**
     * PROVIDE THE ASSET: If hasResource() returned true, Minecraft calls this to get the data.
     * We don't implement any logic here; we just delegate the request to the underlying
     * pack that is connected to the real ZIP file.
     */
    @Override
    public IoSupplier<InputStream> getResource(@NotNull PackType type, @NotNull ResourceLocation location) {
        return this.underlyingPack.getResource(type, location);
    }

    /**
     * THE GATEKEEPER: This is where you provide the assets to the game by either
     * saying "yes, I have it" or "no, I don't."
     */
    @Override
    public void listResources(@NotNull PackType type, @NotNull String namespace, @NotNull String path, @NotNull ResourceOutput consumer) {
        if (directoryCache==null)return;
        ArrayList<String> listedResources = directoryCache.get(getDirectoryKey(namespace,path));
        if (listedResources==null)return;
        for (String resource : listedResources) {
            if (!shouldProvideResource(resource))continue;
            String[] parts = resource.split("/", 3);
            if (parts.length <3)return;
            String namespace1 = parts[1];
            String path1 = parts[2];
            ResourceLocation location = ResourceLocation.tryBuild(namespace1, path1);
            if (location == null) {
                PackManager.LOGGER.warn("Skipping invalid cached resource path: {}", resource);
                return;
            }
            consumer.accept(location,getResource(PackType.CLIENT_RESOURCES,location));
        }
    }

    private boolean shouldProvideResource(String resourcePath) {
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

    private void listResourcesFromZip(){
        PackManagerCache zip_cache = PackManager.load_cache(PackManager.filtered_zip_assets_cache_file);
        if (zip_cache!=null)directoryCache = new HashMap<>(zip_cache.ResourcePackDataCache);
        else {
            directoryCache = new HashMap<>();
            PackManager.filtered_zip_assets_cache_file.delete();
            used_assets_set.forEach(fullResourcePath -> {
                String[] parts = fullResourcePath.split("/", 3);
                        if (parts.length < 3) {
                            // This path is malformed (e.g., doesn't contain "assets/namespace/path"), so we skip it.
                            return;
                        }
                        String namespace = parts[1];
                        String filePath = parts[2]; // e.g., "textures/block/stone.png"
                        String parentDirectory = getParentDirectory(filePath); // -> "textures/block"
                        String directoryKey = getDirectoryKey(namespace, parentDirectory); // -> "minecraft:textures/block"
                        // `computeIfAbsent` is a clean way to either get the existing list for this key
                        // or create a new one if this is the first time we've seen this key.
                        directoryCache.computeIfAbsent(directoryKey, k -> new ArrayList<>()).add(fullResourcePath);
                    });
            PackManager.save_cache(PackManager.filtered_zip_assets_cache_file,new HashMap<>(directoryCache),null,null,null);
        }
    }

    /**
     * Helper function to create the standardized key for the directory map.
     * @param namespace e.g., "minecraft"
     * @param path e.g., "textures/block"
     * @return A standardized key, e.g., "minecraft:textures/block".
     */
    private static String getDirectoryKey(String namespace, String path) {
        return namespace + ":" + path;
    }

    /**
     * Helper function to get the parent directory of a file path.
     * @param path e.g., "textures/block/stone.png"
     * @return The parent directory path, e.g., "textures/block".
     */
    private static String getParentDirectory(String path) {
        int lastSlash = path.lastIndexOf('/');
        // If there's no slash, it's in the root of the namespace (e.g., "pack.mcmeta"), so the path is empty.
        return (lastSlash == -1) ? "" : path.substring(0, lastSlash);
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
    public @NotNull String packId() {
        return "32x_Stylized_Mods_Resources_Configurable";
    }

    @Override
    public boolean isBuiltin() {
        return PackResources.super.isBuiltin();
    }

    @Override
    public void close() {
        this.underlyingPack.close();
    }

    @Override
    public boolean isHidden() {
        return PackResources.super.isHidden();
    }

    @Override
    public @Nullable Collection<PackResources> getChildren() {
        return PackResources.super.getChildren();
    }
}