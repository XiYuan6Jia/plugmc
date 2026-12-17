package com.xiyuan.plugmc.economy.api;

import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * 系统商店目录与受控议价购买 API。
 *
 * <p>通过 {@code Bukkit.getServicesManager().load(ShopCatalogService.class)} 获取；
 * economy 未加载、已停用或尚未完成注册时返回 null。目录方法是只读的，可在任意线程调用；
 * 每次调用都会返回新的不可变列表/记录。购买必须由服务器主线程以在线 {@link Player} 同步调用。</p>
 *
 * <p>议价购买只接受调用方给出的单价，并复用系统商店的每日限购、余额、背包、建材银行抵扣、
 * 交易税和账本记账。API 保证单价大于 0、最多 {@code currency.decimal-places} 位小数、
 * 数量在 1..2304 之间；不强制单价不低于商品原价（底价由调用方在调用前校验）。
 * 货币小数位请用 {@link EconomyService#getDecimalPlaces()} 获取。</p>
 */
public interface ShopCatalogService {
	/**
	 * 当前可购买商品目录的不可变快照，顺序与 goods.yml 一致；每次调用都返回新列表。
	 */
	List<CatalogItem> catalog();

	/**
	 * 按商品 id、材料名或任意中文别名查找（不区分大小写，语义同系统商店）。
	 * 未找到或服务不可用时返回 {@link Optional#empty()}。
	 */
	Optional<CatalogItem> find(String idOrMaterialOrAlias);

	/**
	 * 以商定单价完成一笔真实购买。成功后物品直接进入玩家背包，钱从玩家账上扣除；
	 * 余额不足、限额已满或背包放不下时不会发货。参与购买的中文提示会同步发给该玩家，
	 * 结果里的 {@code message} 是同样的文本，调用方不要重复发送。
	 *
	 * <p>账本原因：议价成交为 {@code SHOP_BARGAIN}（reference 为商品 id）；
	 * 因背包只剩部分空间而退款时使用 {@code SHOP_REFUND}。</p>
	 */
	BargainResult bargainBuy(Player player, String itemId, int quantity, BigDecimal negotiatedUnitPrice);

	/**
	 * 按当前 {@code ShopConfig} 的税率（百分比、向上取整到货币精度）估算交易税。
	 * 入参为 null 或负数时抛出 {@link IllegalArgumentException}；服务不可用时抛出
	 * {@link IllegalStateException}。
	 */
	BigDecimal taxFor(BigDecimal subtotal);

	/**
	 * 商品目录条目。记录与 aliases 列表均为不可变值，可跨线程读取。
	 *
	 * @param id 商品 id（goods.yml 的键）
	 * @param displayName 中文显示名：aliases 第一项，没有 aliases 时回退为 id
	 * @param material Bukkit Material 名（如 STONE）
	 * @param buyPrice 原价，已按货币精度缩放
	 * @param dailyBuyLimit 生效的每日购买上限（商品覆盖值，否则商店全局值；0 表示不限）
	 * @param aliases 全部别名（含中文名与简称），保持 goods.yml 顺序
	 */
	record CatalogItem(
		String id,
		String displayName,
		String material,
		BigDecimal buyPrice,
		int dailyBuyLimit,
		List<String> aliases
	) {
		public CatalogItem {
			aliases = List.copyOf(aliases);
		}
	}

	/**
	 * 议价购买的结构化结果。成功（包括背包只放下部分数量、其余已退款的部分成交）时
	 * {@code success=true} 且 {@code quantity} 为实际交付数量；任何失败时 {@code success=false}、
	 * {@code quantity=0}、各金额字段和 {@code unitPrice} 为带货币精度的 0，
	 * {@code requestedQuantity} 为调用方请求的数量。
	 *
	 * @param success 是否至少交付了一件
	 * @param code 成功或失败原因
	 * @param itemId 商品 id；未找到时为调用方传入的原始查询串（可能为空串）
	 * @param requestedQuantity 请求数量
	 * @param quantity 实际交付数量
	 * @param unitPrice 本次成交的商定单价（已按货币精度缩放）
	 * @param goodsTotal 实际交付数量的货款（不含税）
	 * @param tax 实际交付数量对应的交易税
	 * @param charge 实际应付总额 = goodsTotal + tax
	 * @param bankPaid 实际由建材银行额度抵扣的金额（部分退款后按净额）
	 * @param paid 实际从玩家钱包余额扣除的金额（= charge - bankPaid，部分退款后按净额）
	 * @param net 商店净货款（= goodsTotal，不含税；税费另列）
	 * @param message 已发给玩家的中文提示（多条用换行分隔，失败时为原因文案）
	 */
	record BargainResult(
		boolean success,
		ResultCode code,
		String itemId,
		int requestedQuantity,
		int quantity,
		BigDecimal unitPrice,
		BigDecimal goodsTotal,
		BigDecimal tax,
		BigDecimal charge,
		BigDecimal bankPaid,
		BigDecimal paid,
		BigDecimal net,
		String message
	) {
	}

	/** 议价购买结果码。 */
	enum ResultCode {
		/** 购买成功；若背包中途放不下，quantity 可能小于 requestedQuantity，剩余已退款。 */
		SUCCESS,
		/** player 为 null。 */
		INVALID_PLAYER,
		/** 玩家不在线，无法交付物品。 */
		PLAYER_OFFLINE,
		/** itemId 未匹配任何商品 id / Material / alias。 */
		ITEM_NOT_FOUND,
		/** quantity 不在 1..2304 之间。 */
		INVALID_QUANTITY,
		/** 商定单价为 null、非正数、小数位超出货币精度或大到系统无法安全处理。 */
		INVALID_PRICE,
		/** 系统商店当前被配置为关闭。 */
		SHOP_DISABLED,
		/** 玩家缺少 economy.shop.use 权限。 */
		NO_PERMISSION,
		/** 超过该商品当日剩余购买限额。 */
		DAILY_LIMIT_EXCEEDED,
		/** 背包放不下全部商品，未扣款。 */
		INVENTORY_FULL,
		/** 玩家余额不足以支付扣除建材银行额度后的金额。 */
		INSUFFICIENT_BALANCE,
		/** 账本提交被拒（例如账户冻结或余额校验失败），未发货；或成交后处理失败。 */
		TRANSACTION_FAILED,
		/** 商店服务已停用或尚未就绪（通常发生在插件关闭期间或关闭之后）。 */
		SHOP_UNAVAILABLE
	}
}
