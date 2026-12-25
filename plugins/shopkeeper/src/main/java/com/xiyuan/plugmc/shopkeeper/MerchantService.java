package com.xiyuan.plugmc.shopkeeper;

import com.xiyuan.plugmc.economy.api.EconomyService;
import com.xiyuan.plugmc.economy.api.MerchantAccountService;
import com.xiyuan.plugmc.economy.api.ShopCatalogService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** AI 店主自己的库存与钱包：GUI 直接买卖和议价成交都走这里；所有校验在服务器主线程进行。 */
final class MerchantService {
	private final JavaPlugin plugin;
	private final Store store;
	private volatile EconomyService economy;
	private volatile ShopCatalogService catalog;
	private volatile MerchantAccountService accounts;
	private volatile Runnable onTrade;

	MerchantService(JavaPlugin plugin, Store store) { this.plugin = plugin; this.store = store; }

	void bind(EconomyService economy, ShopCatalogService catalog, MerchantAccountService accounts, Runnable onTrade) {
		this.economy = economy; this.catalog = catalog; this.accounts = accounts; this.onTrade = onTrade;
	}

	boolean ready() { return economy != null && catalog != null && accounts != null && store.config() != null && store.config().shop().enabled(); }

	/** 首次启用：一次性按配置发放基础库存与开店现金。资金与库存各自标记，重启绝不重复发放。 */
	void init() {
		if (!ready()) return;
		ShopkeeperConfig.Shop cfg = store.config().shop();
		String key = cfg.accountKey();
		MerchantBook book = store.merchant();
		List<MerchantBook.Entry> entries = book.snapshotEntries();
		book.ensureEntries(catalog.catalog(), store.config());
		try {
			if (!book.capitalGranted()) {
				MerchantAccountService.Setup s = accounts.setup(key, cfg.openingCoins(), "SHOPKEEPER_OPENING_CAPITAL");
				if (s.created() || s.granted() || cfg.openingCoins().signum() == 0) {
					book.markCapitalGranted(key, s.balance().toPlainString(), "INITIAL_GRANT");
					plugin.getLogger().info("店主开户: account=" + key + " 账面余额=" + economy.format(accounts.balance(key)));
				} else {
					plugin.getLogger().warning("店主账户已存在但不是本次开户创建（account=" + key + "），未标记初始资金已发，请管理员核对账本。");
				}
			} else accounts.ensureAccount(key);
			if (!book.stockGranted() && cfg.grantOnInit()) {
				int granted = book.grantStarterStock(parseStock(cfg.starterStock()));
				plugin.getLogger().info("店主首次配给库存 " + granted + " 件（仅此一次，不会凭空补货）");
			}
			book.migrateListings();
			// 迁移后旧版全员自动回收立即关闭；在 AI 重新给出本周收购清单前 buyback 均为 false。
			book.migrateBuybacks();
		} catch (RuntimeException exception) {
			plugin.getLogger().warning("店主账户/初始库存初始化失败: " + exception.getClass().getSimpleName() + ": " + exception.getMessage());
		}
	}

	private Map<String, Integer> parseStock(List<String> lines) {
		Map<String, Integer> out = new LinkedHashMap<>();
		for (String line : lines) {
			if (line == null) continue;
			String[] parts = line.split("[:=]", 2);
			if (parts.length != 2) continue;
			String query = parts[0].trim(); int qty; try { qty = Integer.parseInt(parts[1].trim()); } catch (RuntimeException e) { continue; }
			if (qty <= 0) continue;
			Optional<ShopCatalogService.CatalogItem> item = catalog.find(query);
			if (item.isPresent()) out.merge(item.get().id(), qty, Integer::sum);
			else plugin.getLogger().warning("shop.starter-stock 有不存在的商品: " + query);
		}
		return out;
	}

	BigDecimal merchantBalance() { try { return accounts == null ? BigDecimal.ZERO : accounts.balance(store.config().shop().accountKey()); } catch (RuntimeException e) { return BigDecimal.ZERO; } }
	BigDecimal playerBalance(Player p) { return economy == null ? BigDecimal.ZERO : economy.getBalance(p.getUniqueId()); }
	BigDecimal price(MerchantBook.Entry e, boolean buy) {
		try { BigDecimal v = new BigDecimal(buy ? e.sellPrice : e.buyPrice); return v.signum() > 0 ? v.setScale(2, RoundingMode.HALF_UP) : null; } catch (RuntimeException ex) { return null; }
	}
	BigDecimal taxFor(BigDecimal goods) {
		if (goods == null || economy == null) return BigDecimal.ZERO.setScale(2);
		try { return catalog.taxFor(goods); } catch (RuntimeException e) { return goods.multiply(new BigDecimal("0.03")).setScale(2, RoundingMode.CEILING); }
	}
	List<MerchantBook.Entry> entries() { return store.merchant().snapshotEntries(); }
	MerchantBook.Entry entry(String id) { return store.merchant().entry(id); }
	int stockKinds() { return store.merchant().stockedKinds(); }
	int stockUnits() { return store.merchant().totalStockUnits(); }

	/** 把店主库存条目转成原版物品（目录所有物品都是无自定义组件的普通材料）。 */
	ItemStack stockStack(MerchantBook.Entry e, int amount) {
		try { return new ItemStack(Material.matchMaterial(e.material), Math.max(1, Math.min(amount, 64))); }
		catch (RuntimeException ex) { return new ItemStack(Material.STONE); }
	}

	int countPlayerItem(Player p, String itemId) {
		MerchantBook.Entry e = entry(itemId); if (e == null) return 0;
		Material mat = Material.matchMaterial(e.material); if (mat == null) return 0;
		int total = 0;
		for (ItemStack stack : p.getInventory().getStorageContents()) {
			if (stack == null || stack.getType() != mat) continue;
			if (isPlainStack(stack)) total += stack.getAmount();
		}
		return total;
	}

	/** 只接受无附魔/无自定义名称/lore/无药水等特殊元数据的普通物品，防止玩家把贵重 NBT 当普通物品卖给店主。 */
	private static boolean isPlainStack(ItemStack stack) {
		if (stack == null || stack.getType().isAir() || !stack.getType().isItem()) return false;
		if (!stack.isSimilar(new ItemStack(stack.getType()))) return false;
		return stack.getAmount() > 0;
	}

	private static final class Tx {
		final String itemId; final int qty; final BigDecimal unit, goods, tax; final boolean buy;
		Tx(String itemId, int qty, BigDecimal unit, BigDecimal goods, BigDecimal tax, boolean buy) { this.itemId=itemId; this.qty=qty; this.unit=unit; this.goods=goods; this.tax=tax; this.buy=buy; }
	}

	/** 玩家从店主买：先校验真实库存、余额、背包容积；资金/库存任何一方失败都回滚，绝不凭空生成。 */
	ShopkeeperPlugin.TradeOutcome buy(Player player, String itemId, int wantedQty, BigDecimal unitPrice, String ledgerReason) {
		if (!ready() || player == null) return fail("店铺暂未开放");
		MerchantBook.Entry e = entry(itemId); if (e == null) return fail("没有这件商品");
		if (unitPrice == null || unitPrice.signum() <= 0) return fail("价格无效");
		int qty = Math.max(1, Math.min(wantedQty, 2304));
		if (wantedQty > qty) return fail("单次数量过多");
		if (!e.listed) return fail(e.displayName + " 暂时没有上架");
		if (e.stock < qty) return fail("店主只剩 " + e.stock + " 个" + e.displayName + "，库存不足");
		BigDecimal unit = unitPrice.setScale(2, RoundingMode.HALF_UP);
		BigDecimal goods = unit.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
		BigDecimal tax = taxFor(goods); BigDecimal charge = goods.add(tax);
		if (economy.getBalance(player.getUniqueId()).compareTo(charge) < 0) return fail("余额不足，需要 " + economy.format(charge) + "，你有 " + economy.format(economy.getBalance(player.getUniqueId())));
		if (!canFit(player, itemId, qty)) return fail("背包空间不足");
		if (!store.merchant().takeStock(itemId, qty)) return fail("店主库存不足");
		MerchantAccountService.TransferResult paid = accounts.playerPays(store.config().shop().accountKey(), player.getUniqueId(), goods, tax, ledgerReason, itemId);
		if (!paid.success()) {
			store.merchant().restoreStock(itemId, qty);
			return fail(paid.message().isBlank() ? "付款失败" : paid.message());
		}
		int added = give(player, itemId, qty);
		int delivered = added;
		if (added < qty) {
			// 背包只能在给物品时变更；部分交付则按交付量保留库存，余款退款。
			store.merchant().restoreStock(itemId, qty - added);
			BigDecimal deliveredGoods = unit.multiply(BigDecimal.valueOf(added)).setScale(2, RoundingMode.HALF_UP);
			BigDecimal deliveredTax = taxFor(deliveredGoods);
			BigDecimal goodsRefund = goods.subtract(deliveredGoods); BigDecimal taxRefund = tax.subtract(deliveredTax);
			if (goodsRefund.signum() > 0 || taxRefund.signum() > 0) accounts.refundPlayer(store.config().shop().accountKey(), player.getUniqueId(), goodsRefund, taxRefund, "SHOPKEEPER_REFUND", itemId);
			if (added <= 0) return fail("背包已满，未扣款");
			qty = added;
		}
		BigDecimal finalGoods = unit.multiply(BigDecimal.valueOf(delivered)).setScale(2, RoundingMode.HALF_UP);
		BigDecimal finalTax = taxFor(finalGoods);
		String msg = "买了 " + delivered + " × " + e.displayName + "，货款 " + economy.format(finalGoods) + "，税 " + economy.format(finalTax) + "，实付 " + economy.format(finalGoods.add(finalTax));
		store.merchant().recordSale(itemId, delivered);
		if (onTrade != null) onTrade.run();
		return new ShopkeeperPlugin.TradeOutcome(true, msg, itemId, delivered, unit);
	}

	/** 玩家把物品卖给店主：仅当本周 AI 收购清单包含该商品且未超本周收购额度，且背包确有这些普通物品、店主钱包确有 gross（含税从货款扣）。 */
	ShopkeeperPlugin.TradeOutcome sell(Player player, String itemId, int wantedQty, BigDecimal unitPrice, String ledgerReason) {
		return sellInternal(player, itemId, wantedQty, unitPrice, ledgerReason, false);
	}

	/**
	 * 玩家主动推销成交（向阿福推销）：即使本周收购清单没有该商品（buyback=false）或额度已用完，
	 * 也可以按谈妥的单价成交。除跳过 buyback 与 buyLimit 检查外，其余校验/转账/回滚与 sell 完全一致。
	 * 服务器仍强制价格上限：单价不得超过 config.bargain().floorFor(e.sellPrice)（当前转售价的 85%）。
	 */
	ShopkeeperPlugin.TradeOutcome sellPitch(Player player, String itemId, int wantedQty, BigDecimal unitPrice, String ledgerReason) {
		return sellInternal(player, itemId, wantedQty, unitPrice, ledgerReason, true);
	}

	/** sell 与 sellPitch 共用的真实成交实现：pitch=true 仅跳过 buyback / buyLimit 与按上限校验，其余步骤与顺序不变。 */
	private ShopkeeperPlugin.TradeOutcome sellInternal(Player player, String itemId, int wantedQty, BigDecimal unitPrice, String ledgerReason, boolean pitch) {
		if (!ready() || player == null) return fail("店铺暂未开放");
		MerchantBook.Entry e = entry(itemId); if (e == null) return fail("没有这件商品");
		if (!pitch && !e.buyback) return fail("阿福本周没有决定收购「" + e.displayName + "」。他只收有把握转卖赚钱的货。");
		if (unitPrice == null || unitPrice.signum() <= 0) return fail("价格无效");
		int qty = Math.max(1, Math.min(wantedQty, 2304)); if (wantedQty > qty) return fail("单次数量过多");
		if (!pitch && (e.buyLimit <= 0 || e.boughtQty + qty > e.buyLimit)) return fail("阿福本周愿意收购「" + e.displayName + "」最多 " + e.buyLimit + " 件，已收 " + e.boughtQty + " 件。");
		if (e.buyPrice == null || new BigDecimal(e.buyPrice).signum() <= 0) return fail("价格无效");
		if (pitch) {
			// 价格权力边界：玩家开价可以高于上限，但店主实际成交单价绝不能超过转售价的 85%（maxAccept）。
			ShopkeeperConfig cfg = store.config();
			BigDecimal sell; BigDecimal maxAccept;
			try { sell = new BigDecimal(e.sellPrice); } catch (RuntimeException ex) { sell = null; }
			maxAccept = sell == null || cfg == null || cfg.bargain() == null || sell.signum() <= 0 ? null : cfg.bargain().floorFor(sell);
			if (maxAccept == null || maxAccept.signum() <= 0) return fail("价格无效");
			if (unitPrice.compareTo(maxAccept) > 0) return fail("这个价阿福收不了，他最多只能按 " + maxAccept.toPlainString() + " 收购 " + e.displayName + "。");
		}
		if (e.stock + qty > e.maxStock) return fail("店主仓库放不下这么多 " + e.displayName);
		int owned = countPlayerItem(player, itemId);
		if (owned < qty) return fail("你背包里只有 " + owned + " 个 " + e.displayName);
		BigDecimal unit = unitPrice.setScale(2, RoundingMode.HALF_UP);
		BigDecimal gross = unit.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
		BigDecimal tax = taxFor(gross);
		if (merchantBalance().compareTo(gross) < 0) return fail("店主现金不足，出价 " + economy.format(gross) + "，店主只有 " + economy.format(merchantBalance()));
		if (!removePlainItems(player, itemId, qty)) return fail("背包中的物品变动，请重试");
		if (!store.merchant().addStock(itemId, qty)) {
			give(player, itemId, qty); return fail("店主仓库已满，未成交");
		}
		MerchantAccountService.TransferResult paid = accounts.shopPays(store.config().shop().accountKey(), player.getUniqueId(), gross, tax, ledgerReason, itemId);
		if (!paid.success()) {
			store.merchant().removeReservedStock(itemId, qty);
			give(player, itemId, qty);
			return fail(paid.message().isBlank() ? "店主付款失败" : paid.message());
		}
		String msg = "卖了 " + qty + " × " + e.displayName + " 给店主，货款 " + economy.format(gross) + "，税 " + economy.format(tax) + "，到手 " + economy.format(gross.subtract(tax));
		store.merchant().recordBuy(itemId, qty);
		if (pitch) {
			// 推销收来的货要能重新卖给玩家：成交后仅把 listed 置 true（不动 buyback 与价格）。
			store.merchant().markListedForPitch(itemId);
		}
		if (onTrade != null) onTrade.run();
		return new ShopkeeperPlugin.TradeOutcome(true, msg, itemId, qty, unit);
	}

	private ShopkeeperPlugin.TradeOutcome fail(String message) { return new ShopkeeperPlugin.TradeOutcome(false, message, null, 0, null); }

	int give(Player player, String itemId, int qty) {
		MerchantBook.Entry e = entry(itemId); if (e == null) return 0;
		Material mat = Material.matchMaterial(e.material); if (mat == null) return 0;
		int max = mat.getMaxStackSize();
		int leftCount = 0;
		for (int offset = 0; offset < qty; offset += max) {
			int batch = Math.min(max, qty - offset);
			Map<Integer, ItemStack> left = player.getInventory().addItem(new ItemStack(mat, batch));
			for (ItemStack stack : left.values()) leftCount += stack.getAmount();
			if (!left.isEmpty()) break;
		}
		return qty - leftCount;
	}

	private boolean canFit(Player player, String itemId, int qty) {
		MerchantBook.Entry e = entry(itemId); if (e == null) return false;
		Material mat = Material.matchMaterial(e.material); if (mat == null) return false;
		int free = 0;
		for (ItemStack stack : player.getInventory().getStorageContents()) {
			if (stack == null || stack.getType().isAir()) free += mat.getMaxStackSize();
			else if (stack.getType() == mat && isPlainStack(stack)) free += Math.max(0, mat.getMaxStackSize() - stack.getAmount());
		}
		return free >= qty;
	}

	private boolean removePlainItems(Player player, String itemId, int qty) {
		MerchantBook.Entry e = entry(itemId); Material mat = e == null ? null : Material.matchMaterial(e.material); if (mat == null) return false;
		int left = qty; ItemStack[] contents = player.getInventory().getStorageContents();
		for (int i = 0; i < contents.length && left > 0; i++) {
			ItemStack stack = contents[i];
			if (stack == null || stack.getType() != mat || !isPlainStack(stack)) continue;
			int take = Math.min(left, stack.getAmount());
			if (take == stack.getAmount()) player.getInventory().setItem(i, null);
			else { ItemStack rest = stack.clone(); rest.setAmount(stack.getAmount() - take); player.getInventory().setItem(i, rest); }
			left -= take;
		}
		return left == 0;
	}
}
