package dev.soundboard;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public class SoundboardClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        Library.init();
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("soundboard", "main"));
        KeyMapping open = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.soundboard.open", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, category));
        KeyMapping stop = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.soundboard.stop", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (open.consumeClick()) client.setScreen(new SoundboardScreen());
            while (stop.consumeClick()) VoicePlugin.stop();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> VoicePlugin.stop());
    }
}
