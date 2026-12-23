package com.xiyuan.plugmc.stocks.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 虚拟公司交易所的纯 Java 核心：报价、买卖、真实经营事件入账、周期结算、实物分红、K 线。
 * 不依赖 Bukkit；所有“真金币”动作通过 {@link Clearing} 回调交给外部账本执行。
 * 非线程安全：由上层在单一锁/主线程内调用。
 */
public final class MarketEngine {
	public static final String LEDGER_BUY = "STOCK_BUY";
	public static final String LEDGER_SELL = "STOCK_SELL";
	public static final String LEDGER_SETTLE = "STOCK_DIVIDEND";

	/** 真金币清算端口：由 economy 的 MerchantAccountService 实现；测试里用内存假实现。 */
	public interface Clearing {
		record SetupResult(boolean success, boolean created, boolean granted, BigDecimal balance, String message) {
		}

		/**
		 * 幂等开户：做市专户不存在时创建，并按 openingBalance 从 system:MINT 一次性注入做市资金；
		 * 已存在时绝不再发钱、不改余额，只返回当前余额。openingBalance 为 0 时只创建零余额账户。
		 */
		SetupResult setup(String accountKey, BigDecimal openingBalance, String reason);

		boolean hasAccount(String accountKey);

		/** 确保账户存在（0 余额，不凭空发钱）。 */
		void ensureAccount(String accountKey);

		BigDecimal balance(String accountKey);

		/** 向公司做市专户注入资金（管理员/测试用，从 MINT 转入）。 */
		boolean fund(String accountKey, BigDecimal amount, String reason);

		/** 玩家向做市专户付款：扣玩家 goods+tax，专户得 goods，税进 TAX。 */
		PayResult playerPays(String accountKey, UUID playerId, BigDecimal goods, BigDecimal tax, String reason, String ref);

		/** 做市专户向玩家付款：专户出 gross，玩家得 gross-tax，税进 TAX。 */
		PayResult accountPays(String accountKey, UUID playerId, BigDecimal gross, BigDecimal tax, String reason, String ref);

		record PayResult(boolean success, String code, String message) {
			public static PayResult ok() {
				return new PayResult(true, "SUCCESS", "");
			}

			public static PayResult fail(String code, String message) {
				return new PayResult(false, code, message);
			}
		}
	}

	/** 实时行情快照（每次读取从头算；纯函数不修改状态）。 */
	public record Quote(
		String code,
		String name,
		BigDecimal value,
		BigDecimal mid,
		BigDecimal bid,
		BigDecimal ask,
		int inventory,
		int initialInventory,
		int totalShares,
		int tradableRemaining,
		BigDecimal cash,
		BigDecimal openCycleRevenue,
		BigDecimal lastCycleRevenue,
		BigDecimal openCycleDividendPool,
		BigDecimal lastCycleDividendPool,
		boolean halted,
		String haltReason,
		long nextSettlementAt,
		BigDecimal referencePrice
	) {
		/** 相对上一结算价/发行价的涨跌幅（%），无上期时 0。 */
		public BigDecimal changePercent(int decimals) {
			if (referencePrice == null || referencePrice.signum() <= 0) {
				return BigDecimal.ZERO;
			}
			return mid.subtract(referencePrice).multiply(BigDecimal.valueOf(100))
				.divide(referencePrice, decimals, RoundingMode.HALF_UP);
		}
	}

	/** 一次交易/结算的失败原因。 */
	enum Fail {
		NONE,
		MARKET_HALTED,
		COMPANY_UNKNOWN,
		BAD_SHARES,
		INSUFFICIENT_INVENTORY,
		INSUFFICIENT_HOLDING,
		HOLDING_LIMIT,
		INSUFFICIENT_CASH,
		INSUFFICIENT_FUNDS,
		FROZEN,
		ACCOUNT_MISSING,
		FUNDING_FAILED,
		LEDGER_FAILED
	}

	private MarketConfig config;
	private final Map<String, CompanySpec> specs;
	private final MarketState state;
	private final Clearing clearing;
	private final String accountPrefix;
	private String lastError = "";

	public MarketEngine(MarketConfig config, Map<String, CompanySpec> specs, MarketState state, Clearing clearing, String accountPrefix) {
		this.config = config;
		this.specs = new LinkedHashMap<>(specs);
		this.state = state;
		this.clearing = clearing;
		this.accountPrefix = accountPrefix == null ? "exchange:stocks:" : accountPrefix;
	}

	public MarketConfig config() {
		return config;
	}

	/**
	 * 热重载运行时参数与事件单价；结构字段（总股本/初始库存/初始价值/分红品）变更需要重启，
	 * 这里遇到结构变更会抛 IllegalStateException 让调用方提示重启，而不是悄悄破坏股份守恒。
	 */
	public void applyReload(MarketConfig newConfig, Map<String, CompanySpec> newSpecs) {
		if (!newSpecs.keySet().equals(specs.keySet())) {
			throw new IllegalStateException("公司清单变更需要重启服务器");
		}
		for (CompanySpec fresh : newSpecs.values()) {
			CompanySpec old = specs.get(fresh.code());
			if (old.totalShares() != fresh.totalShares() || old.initialInventory() != fresh.initialInventory()
				|| old.initialValue().compareTo(fresh.initialValue()) != 0
				|| !old.dividendItem().equals(fresh.dividendItem())
				|| old.marketCapital().compareTo(fresh.marketCapital()) != 0) {
				throw new IllegalStateException(fresh.code() + " 的总股本/初始库存/初始价值/分红品/启动资金变更需要重启服务器");
			}
			specs.put(fresh.code(), fresh);
		}
		this.config = newConfig;
	}

	public MarketState state() {
		return state;
	}

	public Map<String, CompanySpec> specs() {
		return specs;
	}

	public String lastError() {
		return lastError;
	}

	private void fail(Fail fail, String message) {
		this.lastFail = fail;
		this.lastError = message == null ? "" : message;
	}

	private Fail lastFail = Fail.NONE;

	public Fail lastFail() {
		return lastFail;
	}

	private void ok() {
		this.lastFail = Fail.NONE;
		this.lastError = "";
	}

	public String accountKey(String code) {
		return accountPrefix + code.toLowerCase(java.util.Locale.ROOT);
	}

	public CompanySpec spec(String code) {
		return code == null ? null : specs.get(code.toUpperCase(java.util.Locale.ROOT));
	}

	public Company company(String code) {
		return state.companies.get(code);
	}

	public PlayerAccount account(UUID playerId) {
		return playerId == null ? null : state.players.get(playerId.toString());
	}

	public PlayerAccount accountOrCreate(UUID playerId, String name) {
		PlayerAccount account = state.players.computeIfAbsent(playerId.toString(), id -> {
			PlayerAccount a = new PlayerAccount();
			a.playerId = id;
			return a;
		});
		if (name != null && !name.isBlank()) {
			account.name = name;
		}
		return account;
	}

	/**
	 * 初始化/补齐所有公司状态，并按幂等规则确保每家做市专户存在、启动资金只发一次。
	 * @return 本次新开/新注资的公司代码列表（用于启动日志）
	 */
	public List<String> bootstrap(long now) {
		if (state.createdAt == 0) {
			state.createdAt = now;
		}
		List<String> opened = new ArrayList<>();
		for (CompanySpec spec : specs.values()) {
			Company company = state.companies.computeIfAbsent(spec.code(), code -> {
				Company c = new Company();
				c.code = code;
				c.inventory = spec.initialInventory();
				c.value = valueRaw(spec.initialValue());
				return c;
			});
			if (company.inventory < 0 || company.inventory > spec.totalShares()) {
				company.inventory = Math.max(0, Math.min(spec.totalShares(), company.inventory));
			}
			if (new BigDecimal(company.value).signum() <= 0) {
				company.value = valueRaw(spec.initialValue());
			}
			if (company.referencePrice == null || company.referencePrice.isBlank() || new BigDecimal(company.referencePrice).signum() <= 0) {
				company.referencePrice = spec.initialValue().setScale(4, RoundingMode.HALF_UP).toPlainString();
			}
			String key = accountKey(spec.code());
			Clearing.SetupResult setup = clearing.setup(key, Money.scale(spec.marketCapital() == null ? BigDecimal.ZERO : spec.marketCapital(), config.decimals()),
				"STOCK_EXCHANGE_OPENING_CAPITAL");
			if (!setup.success()) {
				fail(Fail.ACCOUNT_MISSING, "做市专户开户失败：" + spec.code() + " " + setup.message());
				throw new IllegalStateException("做市专户开户失败：" + spec.code() + " " + setup.message());
			}
			if (setup.created() && (spec.marketCapital() == null || spec.marketCapital().signum() == 0 || setup.granted())) {
				opened.add(spec.code());
			}
		}
		if (state.nextSettlementAt <= 0) {
			state.nextSettlementAt = nextBoundary(now);
		}
		for (CompanySpec spec : specs.values()) {
			markPrice(spec.code(), now);
		}
		return opened;
	}

	/** 高精度每股价值内部表示（保留 8 位小数，避免每次收入被过度舍入）。 */
	private static String valueRaw(BigDecimal value) {
		return value.setScale(8, RoundingMode.HALF_UP).toPlainString();
	}

	/** 每股价值（展示用 4 位小数）。 */
	public BigDecimal valueOf(String code) {
		Company company = company(code);
		if (company == null) {
			return BigDecimal.ZERO;
		}
		return new BigDecimal(company.value).setScale(4, RoundingMode.HALF_UP);
	}

	// ==================== 行情 ====================

	public Quote quote(String code) {
		CompanySpec spec = spec(code);
		Company company = company(code == null ? null : code.toUpperCase(java.util.Locale.ROOT));
		if (spec == null || company == null) {
			return null;
		}
		BigDecimal value = new BigDecimal(company.value);
		Pricing.PricingState pricingState = new Pricing.PricingState(value, company.inventory);
		BigDecimal mid = Pricing.currentMid(spec, pricingState).setScale(4, RoundingMode.HALF_UP);
		BigDecimal bid = Pricing.currentBid(spec, pricingState, config.halfSpread());
		BigDecimal ask = Pricing.currentAsk(spec, pricingState, config.halfSpread());
		int tradable = Math.max(0, company.inventory);
		return new Quote(
			spec.code(), spec.name(), value.setScale(4, RoundingMode.HALF_UP), mid, bid, ask,
			company.inventory, spec.initialInventory(), spec.totalShares(), tradable,
			clearing.balance(accountKey(spec.code())),
			dec(new BigDecimal(company.cycleRevenue)), dec(new BigDecimal(company.lastCycleRevenue)),
			dec(new BigDecimal(company.cycleDividendPool)), dec(new BigDecimal(company.lastCycleDividendPool)),
			company.halted, company.haltReason == null ? "" : company.haltReason,
			state.nextSettlementAt,
			company.referencePrice == null || company.referencePrice.isBlank() ? BigDecimal.ZERO : new BigDecimal(company.referencePrice)
		);
	}

	public List<Quote> quotes() {
		List<Quote> list = new ArrayList<>();
		for (String code : specs.keySet()) {
			list.add(quote(code));
		}
		return list;
	}

	private static BigDecimal dec(BigDecimal value) {
		return value == null ? BigDecimal.ZERO : value;
	}

	// ==================== 预览与额度 ====================

	/** 下单预览（不改状态）：买入时 cashAmount 是玩家需付（货款+税）；卖出时是玩家将收到（货款−税）。 */
	public record OrderPreview(boolean buy, int shares, BigDecimal goodsTotal, BigDecimal tax, BigDecimal cashAmount,
							   BigDecimal avgPrice, List<BigDecimal> prices, String error) {
		public boolean valid() {
			return error == null || error.isBlank();
		}
	}

	/** 预览一笔买入。error 非空表示该数量不可下单。 */
	public OrderPreview previewBuy(UUID playerId, String code, int shares, BigDecimal walletBalance) {
		CompanySpec spec = spec(code);
		Company company = spec == null ? null : company(spec.code());
		if (spec == null || company == null) {
			return invalidPreview(true, shares, "没有这家公司");
		}
		if (shares <= 0) return invalidPreview(true, shares, "股数必须大于 0");
		if (shares > config.maxOrderShares()) return invalidPreview(true, shares, "单笔最多买入 " + config.maxOrderShares() + " 股");
		if (shares > company.inventory) return invalidPreview(true, shares, "柜台仅剩 " + company.inventory + " 股可卖");
		if (config.maxHoldingRatio().signum() > 0) {
			int held = heldShares(playerId, spec.code());
			int cap = maxHolding(spec);
			if (held + shares > cap) return invalidPreview(true, shares, "每人最多持有 " + cap + " 股（当前 " + held + " 股）");
		}
		Pricing.PricingState pricingState = new Pricing.PricingState(new BigDecimal(company.value), company.inventory);
		List<BigDecimal> prices = Pricing.buyPrices(spec, pricingState, shares, config.halfSpread());
		BigDecimal goods = Money.scale(Pricing.sum(prices), config.decimals());
		BigDecimal tax = config.taxFor(goods);
		BigDecimal charge = goods.add(tax);
		String error = "";
		if (walletBalance != null && walletBalance.compareTo(charge) < 0) {
			error = "余额不足：需要 " + Money.fixed2(charge) + " 金币，当前 " + Money.fixed2(walletBalance);
		}
		return new OrderPreview(true, shares, goods, tax, charge, avgOf(goods, shares), prices, error);
	}

	/** 预览一笔卖出。 */
	public OrderPreview previewSell(UUID playerId, String code, int shares) {
		CompanySpec spec = spec(code);
		Company company = spec == null ? null : company(spec.code());
		if (spec == null || company == null) {
			return invalidPreview(false, shares, "没有这家公司");
		}
		if (shares <= 0) return invalidPreview(false, shares, "股数必须大于 0");
		if (shares > config.maxOrderShares()) return invalidPreview(false, shares, "单笔最多卖出 " + config.maxOrderShares() + " 股");
		int held = heldShares(playerId, spec.code());
		if (shares > held) return invalidPreview(false, shares, "你只持有 " + held + " 股，不能卖出 " + shares + " 股");
		if (company.inventory + shares > spec.initialInventory()) return invalidPreview(false, shares, "做市库存已满");
		Pricing.PricingState pricingState = new Pricing.PricingState(new BigDecimal(company.value), company.inventory);
		List<BigDecimal> prices = Pricing.sellPrices(spec, pricingState, shares, config.halfSpread());
		BigDecimal goods = Money.scale(Pricing.sum(prices), config.decimals());
		BigDecimal tax = config.taxFor(goods);
		BigDecimal net = goods.subtract(tax);
		String error = "";
		if (config.maxHoldingRatio().signum() == 0) {
			// 无持仓限制
		}
		return new OrderPreview(false, shares, goods, tax, net, avgOf(goods, shares), prices, error);
	}

	private OrderPreview invalidPreview(boolean buy, int shares, String error) {
		BigDecimal zero = Money.zero(config.decimals());
		return new OrderPreview(buy, shares, zero, zero, zero, BigDecimal.ZERO, List.of(), error);
	}

	private BigDecimal avgOf(BigDecimal total, int shares) {
		if (shares <= 0) return BigDecimal.ZERO;
		return total.divide(BigDecimal.valueOf(shares), 4, RoundingMode.HALF_UP);
	}

	private int heldShares(UUID playerId, String code) {
		PlayerAccount account = account(playerId);
		Stake stake = account == null ? null : account.stakes.get(code);
		return stake == null ? 0 : stake.shares;
	}

	private int maxHolding(CompanySpec spec) {
		if (config.maxHoldingRatio().signum() <= 0) return spec.totalShares();
		return BigDecimal.valueOf(spec.totalShares()).multiply(config.maxHoldingRatio()).setScale(0, RoundingMode.DOWN).intValue();
	}

	/** 按钱包余额、柜台库存、单笔上限、持仓上限算最多能买多少股（逐股累计含税）。 */
	public int maxAffordableBuy(UUID playerId, String code, BigDecimal walletBalance) {
		CompanySpec spec = spec(code);
		Company company = spec == null ? null : company(spec.code());
		if (spec == null || company == null || company.halted) return 0;
		int limit = Math.min(config.maxOrderShares(), company.inventory);
		if (config.maxHoldingRatio().signum() > 0) {
			limit = Math.min(limit, Math.max(0, maxHolding(spec) - heldShares(playerId, spec.code())));
		}
		BigDecimal balance = walletBalance == null ? BigDecimal.ZERO : walletBalance;
		BigDecimal used = BigDecimal.ZERO;
		int affordable = 0;
		Pricing.PricingState pricingState = new Pricing.PricingState(new BigDecimal(company.value), company.inventory);
		for (int i = 0; i < limit; i++) {
			BigDecimal price = Pricing.ask(spec, pricingState, i, config.halfSpread());
			BigDecimal next = used.add(price);
			// 税按整笔货款向上取整，逐步试算（与 previewBuy 一致）
			BigDecimal goods = Money.scale(next, config.decimals());
			BigDecimal tax = config.taxFor(goods);
			if (goods.add(tax).compareTo(balance) > 0) break;
			used = next;
			affordable++;
		}
		return affordable;
	}

	/** 最多可卖多少股。 */
	public int maxSellable(UUID playerId, String code) {
		PlayerAccount account = account(playerId);
		Stake stake = account == null ? null : account.stakes.get(code);
		return Math.min(config.maxOrderShares(), stake == null ? 0 : stake.shares);
	}

	// ==================== 玩家买入/卖出 ====================

	/**
	 * 玩家按逐股报价向做市商买入 shares 股。真金币从玩家钱包付给做市专户（外加交易税）。
	 * 成功能提交后才会扣库存、加持仓、记成交；任何一步失败不改变状态。
	 */
	public boolean buy(UUID playerId, String playerName, String code, int shares, long now) {
		ok();
		CompanySpec spec = spec(code);
		Company company = spec == null ? null : company(spec.code());
		if (spec == null || company == null) {
			fail(Fail.COMPANY_UNKNOWN, "没有这家公司");
			return false;
		}
		if (company.halted) {
			fail(Fail.MARKET_HALTED, spec.name() + " 已停牌" + (company.haltReason.isBlank() ? "" : "：" + company.haltReason));
			return false;
		}
		if (shares <= 0) {
			fail(Fail.BAD_SHARES, "股数必须大于 0");
			return false;
		}
		if (shares > config.maxOrderShares()) {
			fail(Fail.BAD_SHARES, "单笔最多买入 " + config.maxOrderShares() + " 股");
			return false;
		}
		if (shares > company.inventory) {
			fail(Fail.INSUFFICIENT_INVENTORY, spec.name() + " 柜台仅剩 " + company.inventory + " 股可卖");
			return false;
		}
		PlayerAccount account = account(playerId);
		if (config.maxHoldingRatio().signum() > 0) {
			int held = account == null || account.stakes.get(spec.code()) == null ? 0 : account.stakes.get(spec.code()).shares;
			int cap = BigDecimal.valueOf(spec.totalShares()).multiply(config.maxHoldingRatio())
				.setScale(0, RoundingMode.DOWN).intValue();
			if (held + shares > cap) {
				fail(Fail.HOLDING_LIMIT, "每人最多持有 " + spec.name() + " " + cap + " 股（当前 " + held + " 股）");
				return false;
			}
		}
		Pricing.PricingState pricingState = new Pricing.PricingState(new BigDecimal(company.value), company.inventory);
		List<BigDecimal> prices = Pricing.buyPrices(spec, pricingState, shares, config.halfSpread());
		BigDecimal goodsTotal = Money.scale(Pricing.sum(prices), config.decimals());
		BigDecimal tax = config.taxFor(goodsTotal);
		BigDecimal charge = goodsTotal.add(tax);

		String accountKey = accountKey(spec.code());
		if (!clearing.hasAccount(accountKey)) {
			fail(Fail.ACCOUNT_MISSING, "做市专户尚未开户");
			return false;
		}
		Clearing.PayResult paid = clearing.playerPays(accountKey, playerId, goodsTotal, tax, LEDGER_BUY, "BUY-" + spec.code() + "-" + (state.sequence + 1));
		if (!paid.success()) {
			fail(mapFail(paid.code()), switch (paid.code()) {
				case "INSUFFICIENT_FUNDS" -> "余额不足，需要 " + Money.fixed2(charge) + " 金币";
				case "FROZEN" -> "你的账户支出已被冻结";
				case "INSUFFICIENT_FUNDS_OR_MERCHANT" -> "余额不足";
				default -> paid.message() == null || paid.message().isBlank() ? "付款失败" : paid.message();
			});
			return false;
		}

		// 真金币已经付款成功：下面只改内存，正常不会失败
		company.inventory -= shares;
		PlayerAccount acc = accountOrCreate(playerId, playerName);
		Stake stake = acc.stake(spec.code());
		stake.shares += shares;
		stake.costBasis = Money.scale(new BigDecimal(stake.costBasis).add(charge), config.decimals()).toPlainString();
		BigDecimal avgPrice = goodsTotal.divide(BigDecimal.valueOf(shares), 4, RoundingMode.HALF_UP);
		recordTrade(acc, spec.code(), sideBuy(), shares, goodsTotal, tax, charge.negate(), avgPrice, now);
		recordCompanyTrade(company, acc, spec.code(), sideBuy(), shares, goodsTotal, tax, avgPrice, now);
		return true;
	}

	/** 玩家按逐股报价向做市商卖出 shares 股。做市专户现金不足时拒绝。 */
	public boolean sell(UUID playerId, String playerName, String code, int shares, long now) {
		ok();
		CompanySpec spec = spec(code);
		Company company = spec == null ? null : company(spec.code());
		if (spec == null || company == null) {
			fail(Fail.COMPANY_UNKNOWN, "没有这家公司");
			return false;
		}
		if (company.halted) {
			fail(Fail.MARKET_HALTED, spec.name() + " 已停牌" + (company.haltReason.isBlank() ? "" : "：" + company.haltReason));
			return false;
		}
		if (shares <= 0) {
			fail(Fail.BAD_SHARES, "股数必须大于 0");
			return false;
		}
		if (shares > config.maxOrderShares()) {
			fail(Fail.BAD_SHARES, "单笔最多卖出 " + config.maxOrderShares() + " 股");
			return false;
		}
		PlayerAccount account = account(playerId);
		Stake stake = account == null ? null : account.stakes.get(spec.code());
		int held = stake == null ? 0 : stake.shares;
		if (held < shares) {
			fail(Fail.INSUFFICIENT_HOLDING, "你只持有 " + held + " 股 " + spec.name() + "，不能卖出 " + shares + " 股");
			return false;
		}
		if (company.inventory + shares > spec.initialInventory()) {
			fail(Fail.INSUFFICIENT_INVENTORY, "做市库存已满");
			return false;
		}
		Pricing.PricingState pricingState = new Pricing.PricingState(new BigDecimal(company.value), company.inventory);
		List<BigDecimal> prices = Pricing.sellPrices(spec, pricingState, shares, config.halfSpread());
		BigDecimal goodsTotal = Money.scale(Pricing.sum(prices), config.decimals());
		BigDecimal tax = config.taxFor(goodsTotal);
		BigDecimal net = goodsTotal.subtract(tax);

		String accountKey = accountKey(spec.code());
		if (!clearing.hasAccount(accountKey)) {
			fail(Fail.ACCOUNT_MISSING, "做市专户尚未开户");
			return false;
		}
		Clearing.PayResult paid = clearing.accountPays(accountKey, playerId, goodsTotal, tax, LEDGER_SELL, "SELL-" + spec.code() + "-" + (state.sequence + 1));
		if (!paid.success()) {
			fail(mapFail(paid.code()), switch (paid.code()) {
				case "INSUFFICIENT_FUNDS" -> "做市商现金不足，暂时无法收购（专户余额 " + Money.fixed2(clearing.balance(accountKey)) + " 金币）";
				case "FROZEN" -> "你的账户支出已被冻结";
				default -> paid.message() == null || paid.message().isBlank() ? "收款失败" : paid.message();
			});
			return false;
		}

		// 真金币已经到账：更新本地持仓与库存
		BigDecimal avgBook = stake.shares == 0 ? BigDecimal.ZERO
			: new BigDecimal(stake.costBasis).divide(BigDecimal.valueOf(stake.shares), 8, RoundingMode.HALF_UP);
		BigDecimal removedCost = avgBook.multiply(BigDecimal.valueOf(shares));
		stake.costBasis = Money.scale(new BigDecimal(stake.costBasis).subtract(removedCost).max(BigDecimal.ZERO), config.decimals()).toPlainString();
		stake.shares -= shares;
		company.inventory += shares;
		BigDecimal avgPrice = goodsTotal.divide(BigDecimal.valueOf(shares), 4, RoundingMode.HALF_UP);
		recordTrade(account, spec.code(), sideSell(), shares, goodsTotal, tax, net, avgPrice, now);
		recordCompanyTrade(company, account, spec.code(), sideSell(), shares, goodsTotal, tax, avgPrice, now);
		return true;
	}

	private static String sideBuy() {
		return "BUY";
	}

	private static String sideSell() {
		return "SELL";
	}

	private Fail mapFail(String code) {
		if (code == null) {
			return Fail.LEDGER_FAILED;
		}
		return switch (code) {
			case "INSUFFICIENT_FUNDS" -> Fail.INSUFFICIENT_CASH;
			case "FROZEN" -> Fail.FROZEN;
			case "ACCOUNT_MISSING" -> Fail.ACCOUNT_MISSING;
			default -> Fail.LEDGER_FAILED;
		};
	}

	private void recordTrade(PlayerAccount account, String code, String side, int shares, BigDecimal goodsTotal, BigDecimal tax, BigDecimal cashDelta, BigDecimal avgPrice, long now) {
		TradeRecord record = new TradeRecord();
		record.sequence = ++state.sequence;
		record.ts = now;
		record.code = code;
		record.playerId = account.playerId;
		record.playerName = account.name == null ? "" : account.name;
		record.side = side;
		record.shares = shares;
		record.avgPrice = avgPrice;
		record.goodsTotal = goodsTotal;
		record.tax = tax;
		record.cashDelta = cashDelta;
		account.trades.add(0, record);
		while (account.trades.size() > config.perPlayerHistory()) {
			account.trades.remove(account.trades.size() - 1);
		}
	}

	private void recordCompanyTrade(Company company, PlayerAccount account, String code, String side, int shares, BigDecimal goodsTotal, BigDecimal tax, BigDecimal avgPrice, long now) {
		TradeRecord record = new TradeRecord();
		record.sequence = state.sequence;
		record.ts = now;
		record.code = code;
		record.playerId = account.playerId;
		record.playerName = account.name == null ? "" : account.name;
		record.side = side;
		record.shares = shares;
		record.avgPrice = avgPrice;
		record.goodsTotal = goodsTotal;
		record.tax = tax;
		record.cashDelta = "BUY".equals(side) ? goodsTotal.add(tax).negate() : goodsTotal.subtract(tax);
		company.recentTrades.add(0, record);
		while (company.recentTrades.size() > config.globalTrades()) {
			company.recentTrades.remove(company.recentTrades.size() - 1);
		}
		// K 线：成交按成交均价计入当天
		KlineBar bar = klineFor(company, epochDay(now));
		bar.include(avgPrice.setScale(4, RoundingMode.HALF_UP));
		bar.volumeShares += shares;
		bar.volumeValue = Money.scale(bar.volumeValue.add(goodsTotal), 2);
		// 商行收入：只有成交类交易（商店/市场/拍卖/收购）才计入，股票买卖本身不刷商行业绩。
		// 具体抽成由监听 economy 交易事件的上层调用 recordTradeRevenue 完成，这里只管股票 K 线。
	}

	// ==================== 真实经营事件入账 ====================

	/**
	 * 记一笔真实经营事件：按 key 查单价，计入公司经营收入。
	 * 收入拆分：profitShare 留存进公司抬高每股价值 V；其余进本周期分红池。
	 * @return 实际计入的经营收入（受 per-player-cycle-cap 限制）；0 表示未计入
	 */
	public BigDecimal recordOperatingIncome(String code, String playerId, String eventKey, long quantity, long now) {
		ok();
		CompanySpec spec = spec(code);
		Company company = spec == null ? null : company(spec.code());
		if (spec == null || company == null || quantity <= 0) {
			return BigDecimal.ZERO;
		}
		BigDecimal unit = spec.incomeFor(eventKey);
		if (unit == null || unit.signum() <= 0) {
			return BigDecimal.ZERO;
		}
		BigDecimal amount = unit.multiply(BigDecimal.valueOf(quantity));
		PlayerAccount account = null;
		if (playerId != null) {
			try {
				account = accountOrCreate(UUID.fromString(playerId), null);
			} catch (IllegalArgumentException ignored) {
				account = null;
			}
		}
		if (config.perPlayerCycleCap().signum() > 0 && account != null) {
			Stake stake = account.stakes.get(spec.code());
			BigDecimal used = stake == null ? BigDecimal.ZERO : new BigDecimal(stake.cycleContribution);
			BigDecimal remainingCap = config.perPlayerCycleCap().subtract(used);
			if (remainingCap.signum() <= 0) {
				return BigDecimal.ZERO;
			}
			if (amount.compareTo(remainingCap) > 0) {
				amount = remainingCap;
			}
		}
		creditRevenue(spec, company, amount, now);
		if (account != null) {
			Stake stake = account.stake(spec.code());
			stake.cycleContribution = new BigDecimal(stake.cycleContribution).add(amount).toPlainString();
		}
		return amount;
	}

	/**
	 * 商行（TRADE）收入：按真实成交类交易的成交总额（不含税）乘 tradeRevenueRate 抽成。
	 * 只应由商店/市场/拍卖/收购等真实交易调用；股票买卖与 /pay 转账不计。
	 * @return 实际计入的经营收入
	 */
	public BigDecimal recordTradeRevenue(UUID actor, String eventText, BigDecimal grossWithoutTax, long now) {
		CompanySpec spec = spec("TRADE");
		Company company = company("TRADE");
		if (spec == null || company == null || grossWithoutTax == null || grossWithoutTax.signum() <= 0) {
			return BigDecimal.ZERO;
		}
		BigDecimal amount = grossWithoutTax.multiply(config.tradeRevenueRate()).setScale(6, RoundingMode.HALF_UP);
		if (amount.signum() <= 0) {
			return BigDecimal.ZERO;
		}
		String playerId = actor == null ? null : actor.toString();
		BigDecimal remainingCap = null;
		PlayerAccount account = null;
		if (config.perPlayerCycleCap().signum() > 0 && actor != null) {
			account = accountOrCreate(actor, null);
			Stake stake = account.stakes.get("TRADE");
			BigDecimal used = stake == null ? BigDecimal.ZERO : new BigDecimal(stake.cycleContribution);
			remainingCap = config.perPlayerCycleCap().subtract(used);
			if (remainingCap.signum() <= 0) {
				return BigDecimal.ZERO;
			}
			if (amount.compareTo(remainingCap) > 0) {
				amount = remainingCap;
			}
		} else if (actor != null) {
			account = accountOrCreate(actor, null);
		}
		creditRevenue(spec, company, amount, now);
		if (account != null) {
			Stake stake = account.stake("TRADE");
			stake.cycleContribution = new BigDecimal(stake.cycleContribution).add(amount).toPlainString();
		}
		if (eventText != null && !eventText.isBlank()) {
			addFeed("TRADE", eventText, amount, now);
		}
		return amount;
	}

	/** 直接把经营收入计入公司（已确定金额；不经过单价表）。 */
	private void creditRevenue(CompanySpec spec, Company company, BigDecimal amount, long now) {
		if (amount == null || amount.signum() <= 0) {
			return;
		}
		BigDecimal share = spec.profitShare() == null ? BigDecimal.ZERO : spec.profitShare();
		if (share.signum() < 0) share = BigDecimal.ZERO;
		if (share.compareTo(BigDecimal.ONE) > 0) share = BigDecimal.ONE;
		BigDecimal retained = amount.multiply(share).setScale(6, RoundingMode.HALF_UP);
		BigDecimal dividend = amount.subtract(retained);
		BigDecimal valueDelta = retained.divide(BigDecimal.valueOf(spec.totalShares()), 8, RoundingMode.HALF_UP);
		company.value = new BigDecimal(company.value).add(valueDelta).setScale(8, RoundingMode.HALF_UP).toPlainString();
		company.cycleRevenue = new BigDecimal(company.cycleRevenue).add(amount).toPlainString();
		company.cycleDividendPool = new BigDecimal(company.cycleDividendPool).add(dividend).toPlainString();
		company.totalRevenue = new BigDecimal(company.totalRevenue).add(amount).toPlainString();
		company.lastEventAt = now;
		KlineBar bar = klineFor(company, epochDay(now));
		bar.revenue = Money.scale(bar.revenue.add(amount), 2);
		bar.include(Pricing.currentMid(spec, new Pricing.PricingState(new BigDecimal(company.value), company.inventory)).setScale(4, RoundingMode.HALF_UP));
	}

	/** 记录一条经营快报（同时用于界面展示），最多保留 feedCapacity 条。 */
	public void addFeed(String code, String text, BigDecimal amount, long now) {
		FeedEntry entry = new FeedEntry(now, code, text, Money.scale(amount, config.decimals()));
		state.feed.add(0, entry);
		while (state.feed.size() > config.feedCapacity()) {
			state.feed.remove(state.feed.size() - 1);
		}
		Company company = company(code);
		if (company != null) {
			company.lastEventText = text;
		}
	}

	// ==================== 周期结算与实物分红 ====================

	/** 一份实物分红发放：发给哪个玩家、哪家公司、什么物品、几件。 */
	public record Grant(String playerId, String code, String item, int count) {
	}

	/** 一次周期结算的结果（供消息/日志/测试）。 */
	public static final class SettlementResult {
		public long at;
		public Map<String, BigDecimal> revenue = new LinkedHashMap<>();
		public Map<String, BigDecimal> cost = new LinkedHashMap<>();
		public Map<String, BigDecimal> pool = new LinkedHashMap<>();
		public Map<String, Integer> distributed = new LinkedHashMap<>();
		public Map<String, BigDecimal> carriedPool = new LinkedHashMap<>();
		/** 每个玩家本次实际应发的实物（已记入 pendingItems，等待上层发放到背包/保留待领）。 */
		public List<Grant> grants = new ArrayList<>();
		/** 每个玩家本次应得的小数份额（展示/测试用）。 */
		public List<Entitlement> entitled = new ArrayList<>();
	}

	/** 某玩家在某公司本次结算应得的小数份数。 */
	public record Entitlement(String playerId, String code, String item, BigDecimal units) {
	}

	/**
	 * 执行一次周期结算：先扣经营成本（降低 V），再按当前持股把分红池折算成实物，
	 * 只分给玩家股东（按玩家间持股比例）；小数份额记零头累计；无股东时分红池滚存。
	 * 实物的实际发放（进背包/待领）由上层根据 grants 完成；若某公司暂无可发实物的服务层原因，上层可把未发部分退回 pool。
	 */
	public SettlementResult settle(long now) {
		ok();
		SettlementResult result = new SettlementResult();
		result.at = now;
		for (CompanySpec spec : specs.values()) {
			settleOne(spec, now, result);
		}
		state.nextSettlementAt = nextBoundary(now);
		return result;
	}

	/** 只结算一家公司（管理/测试用，不改变全局下次结算时间）。 */
	public SettlementResult settleCompany(String code, long now) {
		ok();
		SettlementResult result = new SettlementResult();
		result.at = now;
		CompanySpec spec = spec(code);
		if (spec == null) {
			fail(Fail.COMPANY_UNKNOWN, "没有这家公司");
			return result;
		}
		settleOne(spec, now, result);
		return result;
	}

	private void settleOne(CompanySpec spec, long now, SettlementResult result) {
		{
			Company company = company(spec.code());
			if (company == null) {
				return;
			}
			// 经营成本：扣减每股价值，不低于 MIN_VALUE
			BigDecimal cost = spec.operatingCost() == null ? BigDecimal.ZERO : spec.operatingCost();
			BigDecimal perShareCost = cost.divide(BigDecimal.valueOf(spec.totalShares()), 10, RoundingMode.HALF_UP);
			BigDecimal value = new BigDecimal(company.value).subtract(perShareCost);
			if (value.compareTo(MarketConfig.MIN_VALUE) < 0) {
				value = MarketConfig.MIN_VALUE;
			}
			company.value = value.setScale(8, RoundingMode.HALF_UP).toPlainString();
			// 结算价：扣完成本后的中间价，作为下一期的涨跌幅参考价
			company.referencePrice = Pricing.currentMid(spec, new Pricing.PricingState(new BigDecimal(company.value), company.inventory))
				.setScale(4, RoundingMode.HALF_UP).toPlainString();
			markPrice(spec.code(), now);

			BigDecimal revenue = new BigDecimal(company.cycleRevenue);
			BigDecimal pool = new BigDecimal(company.cycleDividendPool);
			company.lastCycleRevenue = revenue.toPlainString();
			company.lastCycleDividendPool = pool.toPlainString();
			company.cycleRevenue = "0";
			company.cycleDividendPool = "0";
			company.lastSettledAt = now;
			company.lastCycleDistributed.clear();
			result.revenue.put(spec.code(), revenue);
			result.cost.put(spec.code(), cost);
			result.pool.put(spec.code(), pool);

			// 先累计零头：每位股东本期应得份数 = pool / unitValue × 持股 / 玩家持股总数
			int totalPlayerShares = 0;
			Map<UUID, Stake> holders = new LinkedHashMap<>();
			for (Map.Entry<String, PlayerAccount> entry : state.players.entrySet()) {
				Stake stake = entry.getValue().stakes.get(spec.code());
				if (stake != null && stake.shares > 0) {
					holders.put(UUID.fromString(entry.getKey()), stake);
					totalPlayerShares += stake.shares;
				}
			}
			if (totalPlayerShares == 0) {
				// 没有股东：分红池滚存
				company.cycleDividendPool = pool.toPlainString();
				result.carriedPool.put(spec.code(), pool);
			} else {
				BigDecimal totalUnits = pool.divide(spec.dividendUnitValue(), 8, RoundingMode.DOWN);
				for (Map.Entry<UUID, Stake> entry : holders.entrySet()) {
					Stake stake = entry.getValue();
					BigDecimal entitlement = totalUnits.multiply(BigDecimal.valueOf(stake.shares))
						.divide(BigDecimal.valueOf(totalPlayerShares), 8, RoundingMode.DOWN);
					BigDecimal accumulated = new BigDecimal(stake.dividendCarry).add(entitlement);
					int whole = accumulated.setScale(0, RoundingMode.FLOOR).intValue();
					BigDecimal carry = accumulated.subtract(BigDecimal.valueOf(whole));
					stake.dividendCarry = carry.toPlainString();
					stake.totalDividendUnits = new BigDecimal(stake.totalDividendUnits).add(entitlement).toPlainString();
					result.entitled.add(new Entitlement(entry.getKey().toString(), spec.code(), spec.dividendItem(), entitlement));
					if (whole > 0) {
						stake.pendingItems.merge(spec.dividendItem(), whole, Integer::sum);
						result.grants.add(new Grant(entry.getKey().toString(), spec.code(), spec.dividendItem(), whole));
						result.distributed.merge(spec.code(), whole, Integer::sum);
					}
				}
				// 所有股东小数份额被截断的尾差：不留在分红池，记交易所清算损耗（内部估值），
				// 保证“分红池已清、发放总量 ≤ 应发比例”，不会凭空多发。
				company.lastCycleDividendPool = pool.toPlainString();
			}
			int distributedCount = result.distributed.getOrDefault(spec.code(), 0);
			if (distributedCount > 0) {
				company.lastCycleDistributed.put(spec.dividendItem(), distributedCount);
			}
			// 本周期收入贡献上限按周期清零（含没有持股的贡献者）
			for (PlayerAccount account : state.players.values()) {
				Stake stake = account.stakes.get(spec.code());
				if (stake != null) {
					stake.cycleContribution = "0";
				}
			}
		}
	}

	/** 下一个结算边界：默认按固定周期从 0 点对齐（1d=次日 00:00 北京时间；1h=下一个整点）。 */
	public long nextBoundary(long now) {
		long period = config.settlementPeriodMillis();
		java.time.ZoneId zone = java.time.ZoneId.of("Asia/Shanghai");
		java.time.ZonedDateTime zdt = java.time.Instant.ofEpochMilli(now).atZone(zone);
		if (period == 86_400_000L) {
			java.time.ZonedDateTime next = zdt.toLocalDate().plusDays(1).atStartOfDay(zone);
			return next.toInstant().toEpochMilli();
		}
		long local = zdt.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli();
		long offset = now - local;
		return local + (offset / period + 1) * period;
	}

	/** 把某玩家待领的某个/全部实物标记为已领（成功发出后调用）。 */
	public void markClaimed(UUID playerId, String code, String item, int count) {
		PlayerAccount account = account(playerId);
		if (account == null) {
			return;
		}
		Stake stake = account.stakes.get(code);
		if (stake == null) {
			return;
		}
		int pending = stake.pendingItems.getOrDefault(item, 0);
		int taken = Math.min(pending, Math.max(0, count));
		if (taken <= 0) {
			return;
		}
		int left = pending - taken;
		if (left <= 0) {
			stake.pendingItems.remove(item);
		} else {
			stake.pendingItems.put(item, left);
		}
		stake.receivedItems.merge(item, taken, Integer::sum);
	}

	/** 某玩家全部待领份数（用于提示）。 */
	public int pendingTotal(UUID playerId) {
		PlayerAccount account = account(playerId);
		if (account == null) {
			return 0;
		}
		int total = 0;
		for (Stake stake : account.stakes.values()) {
			total += stake.pendingCount();
		}
		return total;
	}

	// ==================== 停牌 / 管理 ====================

	public boolean halt(String code, String reason) {
		Company company = company(normalize(code));
		if (company == null) {
			return false;
		}
		company.halted = true;
		company.haltReason = reason == null ? "" : reason;
		return true;
	}

	public boolean resume(String code) {
		Company company = company(normalize(code));
		if (company == null) {
			return false;
		}
		company.halted = false;
		company.haltReason = "";
		return true;
	}

	public boolean fundCompany(String code, BigDecimal amount, String reason) {
		ok();
		CompanySpec spec = spec(code);
		if (spec == null || amount == null || amount.signum() <= 0) {
			fail(Fail.COMPANY_UNKNOWN, "公司或金额无效");
			return false;
		}
		String key = accountKey(spec.code());
		if (!clearing.hasAccount(key)) {
			clearing.ensureAccount(key);
		}
		boolean ok = clearing.fund(key, Money.scale(amount, config.decimals()), reason == null || reason.isBlank() ? "STOCK_EXCHANGE_ADMIN_FUND" : reason);
		if (!ok) {
			fail(Fail.FUNDING_FAILED, "追加做市资金失败");
			return false;
		}
		return true;
	}

	private String normalize(String code) {
		return code == null ? null : code.toUpperCase(java.util.Locale.ROOT);
	}

	// ==================== K 线 ====================

	public static long epochDay(long now) {
		return java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.of("Asia/Shanghai")).toLocalDate().toEpochDay();
	}

	private KlineBar klineFor(Company company, long epochDay) {
		KlineBar bar = company.klines.get(epochDay);
		if (bar == null) {
			BigDecimal open;
			if (company.klines.isEmpty()) {
				open = BigDecimal.valueOf(0);
			} else {
				long prevDay = epochDay - 1;
				KlineBar previous = company.klines.get(prevDay);
				open = previous == null || previous.close == null ? lastKnownPrice(company) : previous.close;
				if (open == null || open.signum() <= 0) open = BigDecimal.ZERO;
			}
			bar = new KlineBar(epochDay, open);
			if (open.signum() <= 0) {
				// 没有历史收盘：开盘价留到 include 第一笔价格时补齐
				bar.open = BigDecimal.ZERO;
			}
			company.klines.put(epochDay, bar);
			trimKlines(company);
		}
		return bar;
	}

	private BigDecimal lastKnownPrice(Company company) {
		BigDecimal latest = BigDecimal.ZERO;
		long best = Long.MIN_VALUE;
		for (Map.Entry<Long, KlineBar> entry : company.klines.entrySet()) {
			if (entry.getKey() > best && entry.getValue().close != null && entry.getValue().close.signum() > 0) {
				best = entry.getKey();
				latest = entry.getValue().close;
			}
		}
		return latest;
	}

	private void trimKlines(Company company) {
		while (company.klines.size() > config.klineMaxDays()) {
			long oldest = Long.MAX_VALUE;
			for (Long key : company.klines.keySet()) {
				if (key < oldest) oldest = key;
			}
			company.klines.remove(oldest);
		}
	}

	/** 把当前中间价记入当天 K 线（结算后调用，让 K 线反映每股价值变化）。 */
	public void markPrice(String code, long now) {
		Company company = company(normalize(code));
		CompanySpec spec = spec(code);
		if (company == null || spec == null) {
			return;
		}
		BigDecimal mid = Pricing.currentMid(spec, new Pricing.PricingState(new BigDecimal(company.value), company.inventory))
			.setScale(4, RoundingMode.HALF_UP);
		klineFor(company, epochDay(now)).include(mid);
	}

	/** 下一次结算时间（epoch 毫秒）。 */
	public long nextSettlementAt() {
		return state.nextSettlementAt;
	}

	/** 当前自然日的 K 线（没有成交/事件时，用当前中间价补一根，便于看图）。 */
	public KlineBar currentBar(String code, long now) {
		Company company = company(normalize(code));
		CompanySpec spec = spec(code);
		if (company == null || spec == null) {
			return null;
		}
		Company clone;
		// 不修改状态：用临时副本算当天的实时 bar
		KlineBar existing = company.klines.get(epochDay(now));
		BigDecimal mid = Pricing.currentMid(spec, new Pricing.PricingState(new BigDecimal(company.value), company.inventory)).setScale(4, RoundingMode.HALF_UP);
		if (existing == null) {
			BigDecimal open = lastKnownPrice(company);
			KlineBar bar = new KlineBar(epochDay(now), open);
			bar.low = open.signum() > 0 ? open : mid;
			bar.include(mid);
			return bar;
		}
		KlineBar copy = new KlineBar();
		copy.epochDay = existing.epochDay;
		copy.open = existing.open;
		copy.high = existing.high;
		copy.low = existing.low;
		copy.close = existing.close;
		copy.volumeShares = existing.volumeShares;
		copy.volumeValue = existing.volumeValue;
		copy.revenue = existing.revenue;
		copy.include(mid);
		return copy;
	}

	/** 升序排列的历史日 K 线（含今天），只保留最近 maxDays 根。 */
	public List<KlineBar> klines(String code, long now, int maxDays) {
		Company company = company(normalize(code));
		if (company == null) {
			return List.of();
		}
		List<KlineBar> bars = new ArrayList<>();
		for (Map.Entry<Long, KlineBar> entry : company.klines.entrySet()) {
			if (entry.getKey() < epochDay(now)) {
				bars.add(entry.getValue());
			}
		}
		bars.sort(Comparator.comparingLong(b -> b.epochDay));
		KlineBar today = currentBar(code, now);
		if (today != null) {
			bars.add(today);
		}
		int from = Math.max(0, bars.size() - maxDays);
		return List.copyOf(bars.subList(from, bars.size()));
	}

	// ==================== 对账 ====================

	/** 对账结果：股份守恒、公司现金账实一致等。 */
	public record AuditCheck(String name, boolean passed, String detail) {
	}

	public List<AuditCheck> auditChecks() {
		List<AuditCheck> checks = new ArrayList<>();
		for (CompanySpec spec : specs.values()) {
			Company company = company(spec.code());
			if (company == null) {
				checks.add(new AuditCheck(spec.code() + " 状态存在", false, "缺失"));
				continue;
			}
			long playerShares = 0;
			for (PlayerAccount account : state.players.values()) {
				Stake stake = account.stakes.get(spec.code());
				if (stake != null) {
					if (stake.shares < 0) {
						checks.add(new AuditCheck(spec.code() + " 持仓非负", false, account.name + " 持仓 " + stake.shares));
					}
					playerShares += stake.shares;
				}
			}
			int locked = spec.totalShares() - spec.initialInventory();
			long total = (long) company.inventory + playerShares + locked;
			checks.add(new AuditCheck(spec.name() + " 股份守恒", total == spec.totalShares(),
				"柜台 " + company.inventory + " + 玩家 " + playerShares + " + 锁定 " + locked + " = " + total + " / " + spec.totalShares()));
			BigDecimal cash = clearing.balance(accountKey(spec.code()));
			checks.add(new AuditCheck(spec.name() + " 做市专户余额非负", cash.signum() >= 0, Money.fixed2(cash)));
		}
		return List.copyOf(checks);
	}
}
