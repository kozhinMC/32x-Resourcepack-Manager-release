
package com.stylized_resourcepack_manager.resourcepack_manager_k;


import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.stylized_resourcepack_manager.resourcepack_manager_k.cache_tables.PackManagerCache;
import com.stylized_resourcepack_manager.resourcepack_manager_k.configs.BlackListsConfigs;
import com.stylized_resourcepack_manager.resourcepack_manager_k.configs.ModOverrideConfigManager;
import com.stylized_resourcepack_manager.resourcepack_manager_k.configs.ResourceManagerConfigK;
import net.minecraft.ResourceLocationException;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import net.minecraft.server.packs.repository.KnownPack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class DynamicResourcePack implements PackResources{

    private ZipFile zipFile; // The connection to the ZIP file
    private static Set<String> used_assets_set;
    private static Map<String,ArrayList<String>> directoryCache;

    public DynamicResourcePack(Set<String> allKnownPaths1) throws IOException {
        // Open the zip file once and keep it open until close() is called
        zipFile = new ZipFile(PackManager.targetPackFile);
        used_assets_set = allKnownPaths1;
        listResourcesFromZip();
    }

    // --- DELEGATED METHODS NOW REIMPLEMENTED USING ZipFile ---

    @Override
    public @NotNull Set<String> getNamespaces(@NotNull PackType type) {
        // just passing back what we found might not be safe at all
        return PackManager.SCANNED_NAMESPACES;
    }

    @Override
    public IoSupplier<InputStream> getResource(@NotNull PackType type, @NotNull ResourceLocation location) {
        if (open())return null;
        final ZipEntry entry = zipFile.getEntry("assets/" + location.getNamespace() + "/" + location.getPath());
        if (entry != null) return () -> zipFile.getInputStream(entry);
        return null;
    }

    @Override
    public void listResources(@NotNull PackType type, @NotNull String namespace, @NotNull String path, @NotNull ResourceOutput consumer) {
        if (open())return;
        if (directoryCache==null)return;
        ArrayList<String> listedResources = directoryCache.get(getDirectoryKey(namespace,path));
        if (listedResources==null)return;
        for (String resource : listedResources) {
            if (!shouldProvideResource(resource))continue;
            try {
                // Step 1: Use the saved name to FIND the entry in the open zip file.
                ZipEntry foundEntry = zipFile.getEntry(resource);

                // If the file exists in the current zip (it should if the cache is valid)
                if (foundEntry != null) {
                    // Step 2: Create the ResourceLocation from the name.
                    // We parse "assets/namespace/path"
                    String[] parts = resource.split("/", 3);
                    if (parts.length <3)return;
                    String namespace1 = parts[1];
                    String path1 = parts[2];
                    ResourceLocation location = ResourceLocation.tryBuild(namespace1, path1);
                    if (location == null) {
                        PackManager.LOGGER.warn("Skipping invalid cached resource path: {}", resource);
                        return;
                    }
                    consumer.accept(location, () -> {
                        try {
                            // This code runs LATER, when Minecraft actually needs the file data.
                            return zipFile.getInputStream(foundEntry);
                        } catch (IOException e) {
                            // The lambda needs to handle the IOException.
                            // Rethrowing it as an UncheckedIOException is a standard way to do this.
                            throw new UncheckedIOException(e);
                        }
                    });
                }
            } catch (ResourceLocationException | ArrayIndexOutOfBoundsException e) {
                // This catches errors if a bad name somehow got into the cache.
                PackManager.LOGGER.warn("Skipping invalid cached resource path: {}", resource);
            }
        }
    }

    @Nullable
    @Override
    public <T> T getMetadataSection(@NotNull MetadataSectionType<T> deserializer) {
        if (open())return null;
        // Find the pack.mcmeta file
        final ZipEntry metadataEntry = zipFile.getEntry("pack.mcmeta");
        if (metadataEntry == null) {
            return null; // The pack has no metadata file at all.
        }
        try (InputStream stream = zipFile.getInputStream(metadataEntry)) {
            // Read the entire file into a JsonObject
            JsonObject json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            String sectionName = deserializer.name();
            if (json.has(sectionName)) {
                // Only if it exists, get the section and pass it to the deserializer.
                // We also ensure it's a JsonObject, as expected by the deserializer.
                if (json.get(sectionName).isJsonObject()) {
                    return deserializer.codec().parse(JsonOps.INSTANCE, json.get(sectionName))
                            .getOrThrow(IllegalStateException::new);
                }
            }
            return null;

        } catch (Exception e) {
            // It's good practice to catch potential parsing errors too.
            // You can log the error if you want.
            // LOGGER.error("Failed to parse pack.mcmeta for " + packId(), e);
            return null;
        }
    }

    @Override
    public @NotNull PackLocationInfo location() {
        return new PackLocationInfo(this.packId(), Component.literal(PackManager.VIRTUAL_PACK.packId()), PackSource.BUILT_IN,Optional.of(KnownPack.vanilla("")));
    }

    @Override
    public void close() {
        if (zipFile==null)return;
        // This is now very important! It closes the zip file handle.
        try {
            zipFile.close();
        } catch (IOException e) {
            PackManager.LOGGER.error("Couldn't Close Dynamic Resource Pack Zip File {}",zipFile.getName());
        }
    }

    private boolean open(){
        if (zipFile==null){
            try {
                zipFile = new ZipFile(PackManager.targetPackFile);
            } catch (IOException ex) {
                ex.printStackTrace();
                return true;
            }
            return false;
        }
        try {
//            System.out.println("Attempting to access the closed ZipFile...");
            zipFile.getEntry("pack.mcmeta");
        } catch (IllegalStateException e) {
            try {
                zipFile = new ZipFile(PackManager.targetPackFile);
            } catch (IOException ex) {
                ex.printStackTrace();
                return true;
            }
//            System.err.println("Caught expected exception: " + e.getMessage());
        }
        return false;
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
//        if (zipFile!=null){
//            try {
//                zipFile.close();
//            } catch (IOException e) {
//                PackManager.LOGGER.error("Couldn't Close Dynamic Resource Pack Zip File {}",zipFile.getName());
//            }
//            zipFile = null;
//        }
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
        if (open())return;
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

    @Nullable
    @Override
    public IoSupplier<InputStream> getRootResource(String @NotNull ... p_252049_) {
        return null;
    }

    @Override
    public @NotNull String packId() {
        return "32x_Stylized_Mods_Resources_Configurable";
    }

    @Override
    public @NotNull Optional<KnownPack> knownPackInfo() {
        return PackResources.super.knownPackInfo();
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