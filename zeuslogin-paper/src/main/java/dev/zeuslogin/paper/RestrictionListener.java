package dev.zeuslogin.paper;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

/**
 * Tudo que um jogador nao autenticado NAO pode fazer.
 *
 * <p>Todo handler comeca pelo mesmo atalho: se ninguem esta trancado, sai na primeira
 * linha. Num servidor cheio de gente ja logada isso deixa o custo do plugin proximo de
 * zero, inclusive no PlayerMoveEvent - que e o evento mais quente do jogo.
 */
public final class RestrictionListener implements Listener {

    private final ZeusLoginPaper plugin;

    public RestrictionListener(ZeusLoginPaper plugin) {
        this.plugin = plugin;
    }

    private boolean allowed(Player player) {
        return plugin.getRegistry().isEmpty() || !plugin.getRegistry().isLocked(player);
    }

    /**
     * Congela a posicao mas deixa olhar em volta - travar a camera junto passa sensacao
     * de servidor quebrado.
     *
     * <p>PlayerTeleportEvent e subclasse de PlayerMoveEvent, entao chega aqui tambem.
     * Ignorar teleporte e proposital: sem isso o plugin cancelaria o teleporte de spawn
     * de qualquer outro plugin.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!plugin.isBlockMovement() || event instanceof PlayerTeleportEvent) {
            return;
        }
        if (allowed(event.getPlayer())) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ()) {
            return; // so girou a cabeca
        }
        Location frozen = from.clone();
        frozen.setYaw(to.getYaw());
        frozen.setPitch(to.getPitch());
        event.setTo(frozen);
        plugin.warn(event.getPlayer());
    }

    /**
     * Rede de seguranca: os comandos ja sao barrados no proxy, mas um comando registrado
     * so no backend nao pode escapar se o proxy for reiniciado sem o plugin.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.isBlockCommands() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
        plugin.warn(event.getPlayer());
    }

    /**
     * Tab do chat de comandos. Sem isto, quem nao autenticou ainda descobre pelo Tab os
     * comandos e argumentos (nicks online, warps, homes...) que outros plugins oferecem.
     *
     * <p>Roda fora da thread principal: so le o mapa (ConcurrentHashMap) e cancela - nada
     * de mandar mensagem daqui.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTabComplete(AsyncTabCompleteEvent event) {
        if (!plugin.isBlockCommands() || !(event.getSender() instanceof Player player) || allowed(player)) {
            return;
        }
        event.setCancelled(true);
    }

    /**
     * Arvore de comandos que o cliente recebe (a que alimenta o autocompletar e o
     * destaque em vermelho de comando invalido). Trancado, recebe vazia; ao destravar,
     * {@link ZeusLoginPaper#unlock} pede ao servidor para reenviar a lista completa.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandSend(PlayerCommandSendEvent event) {
        if (!plugin.isBlockCommands() || allowed(event.getPlayer())) {
            return;
        }
        event.getCommands().clear();
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!plugin.isBlockChat() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
        plugin.warn(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (!plugin.isBlockInteraction() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
        plugin.warn(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (!plugin.isBlockInteraction() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
        plugin.warn(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!plugin.isBlockInteraction() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!plugin.isBlockInteraction() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
    }

    /** Placa: escrever texto e acao no mundo, mesmo sem clicar em nada depois. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSignChange(SignChangeEvent event) {
        if (!plugin.isBlockInteraction() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
    }

    /**
     * Livro e pena: o cliente manda o conteudo pronto num pacote proprio, sem passar por
     * PlayerInteractEvent - so cancelar a interacao nao segura isso.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEditBook(PlayerEditBookEvent event) {
        if (!plugin.isBlockInteraction() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDropItem(PlayerDropItemEvent event) {
        if (!plugin.isBlockInventory() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (!plugin.isBlockInventory() || allowed(event.getPlayer())) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!plugin.isBlockInventory() || !(event.getEntity() instanceof Player player) || allowed(player)) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!plugin.isBlockInventory() || !(event.getPlayer() instanceof Player player) || allowed(player)) {
            return;
        }
        event.setCancelled(true);
        plugin.warn(player);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!plugin.isBlockInventory() || !(event.getWhoClicked() instanceof Player player) || allowed(player)) {
            return;
        }
        event.setCancelled(true);
    }

    /**
     * Arrastar item pelo inventario (segurar o clique e passar por varios slots) e um
     * evento SEPARADO do clique - cancelar InventoryClickEvent nao pega isso, e sem este
     * handler quem nao autenticou ainda reorganizava o inventario inteiro.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!plugin.isBlockInventory() || !(event.getWhoClicked() instanceof Player player) || allowed(player)) {
            return;
        }
        event.setCancelled(true);
    }

    /** Ninguem pode matar - nem morrer - preso na tela de login. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!plugin.isBlockDamage() || !(event.getEntity() instanceof Player player) || allowed(player)) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (!plugin.isBlockDamage() || !(event.getDamager() instanceof Player player) || allowed(player)) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent event) {
        if (!plugin.isBlockDamage() || !(event.getEntity() instanceof Player player) || allowed(player)) {
            return;
        }
        event.setCancelled(true);
    }
}
