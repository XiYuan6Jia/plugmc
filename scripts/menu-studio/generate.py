"""Build an offline reference from checked-in Paper sources and reviewed routes."""
import hashlib
import json
from pathlib import Path
import re
import sys

import yaml

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
PLUGINS = ROOT / 'plugins'
pages = []
links = []
commands = []
sources = {}
manager = 'server-menu/MenuManager'


def read(path):
    raw = path.read_text(encoding='utf-8').replace('\r\n', '\n')
    sources[path.relative_to(ROOT).as_posix()] = hashlib.sha256(raw.encode()).hexdigest()[:12]
    return raw


def resolve(src):
    plugin, name = src.split('/')
    path, = (PLUGINS / plugin / 'src/main/java').rglob(name + '.java')
    rel = path.relative_to(ROOT).as_posix()
    if rel not in sources:
        read(path)
    return rel


def page(key, title, back, src=manager, cmd='', rows=6, nav=(45, 49), note=''):
    pages.append(dict(id=key, title=title, back=back, source=resolve(src), cmd=cmd,
                      rows=rows, backSlot=nav[0] if back else None, closeSlot=nav[1], note=note))


def link(parent, slot, label, target='', cmd='', action='', permission='', material='', note=''):
    # A stable id identifies an entrance, not its (possibly shared) destination.
    index = slot if slot is not None else 'd' + str(sum(
        e['parent'] == parent and e['slot'] is None for e in links))
    links.append(dict(id=f'{parent}-{index}', parent=parent, slot=slot, label=label,
                      target=target, cmd=cmd, action=action, permission=permission,
                      material=material, note=note))


def buttons(parent, *items):
    for slot, label, dest, *args in items:
        if dest.startswith('/'):
            link(parent, slot, label, '', dest, *args)
        elif dest.startswith('@'):
            link(parent, slot, label, '', '', dest[1:], *args)
        else:
            link(parent, slot, label, dest, *args)


for path in sorted(PLUGINS.glob('*/src/main/resources/plugin.yml')):
    doc = yaml.safe_load(read(path))
    for name, options in (doc.get('commands') or {}).items():
        options = options or {}
        commands.append(dict(plugin=path.relative_to(PLUGINS).parts[0], cmd='/' + name,
                             usage=options.get('usage', '/' + name), label=options.get('description', ''),
                             permission=options.get('permission', ''), aliases=options.get('aliases', [])))

java = read(ROOT / resolve(manager))
layout = read(ROOT / resolve('server-menu/MenuLayout'))
config = yaml.safe_load(read(PLUGINS / 'server-menu/src/main/resources/config.yml'))
page('main', '服务器菜单', '', cmd='/menu', nav=(None, 49),
     note='Shift + F · v18 内置布局，按测试服已合并的快捷入口、相关插件启用及完整权限展示。活动对局中优先打开小游戏。')
# v18 test server includes the older shortcuts retained across config migrations.
main = {int(k): v for k, v in config['menu']['items'].items()}
for slot, label, action, material, perm in [
        (24, '装备外观', 'cosmetic_panel', 'LEATHER_CHESTPLATE', ''),
        (41, '插件列表', 'plugin_list', 'BOOKSHELF', ''),
        (42, '回收箱', 'vault_panel', 'CHEST', 'economy.vault.use'),
        (45, '星际巨构', 'mega_panel', 'END_CRYSTAL', ''),
        (46, '我的列车', 'train_panel', 'MINECART', 'train.use')]:
    main.setdefault(slot, dict(name=label, action=action, material=material, permission=perm))

targets = {'hub_economy': 'economy', 'hub_world': 'world', 'hub_community': 'community',
           'shopkeeper_panel': 'afu', 'vault_panel': 'vault', 'cloudmachine_panel': 'cloud',
           'train_panel': 'train', 'plugin_list': 'plugins', 'cosmetic_panel': 'cosmetic',
           'mega_panel': 'mega', 'stocks_panel': 'stocks', 'hub_panel': 'hub',
           'news_panel': 'news', 'homes': 'homes', 'ride': 'ride', 'alerts': 'alerts',
           'help': 'help', 'economy_admin': 'ecoAdmin'}


def builtin(parent, slot, name, action, value='', permission='', material='', **extra):
    label = re.sub(r'&[a-fr0-9l]', '', name).split('：')[0]
    cmd = '/' + value if action == 'player_command' else {
        'daily': '/daily', 'mega_panel': '/mega menu', 'news_panel': '/news',
        'cosmetic_panel': '/cosmetic'}.get(action, '')
    link(parent, slot, label, value if action == 'player_command' else targets.get(action, ''),
         cmd, action, permission, material)


for dest, src in re.findall(r'result.put\((\d+), configured.get\((\d+)\)\)', layout):
    if main[int(src)]['action'] not in ('none', 'close'):
        builtin('main', int(dest), **main[int(src)])
shortcuts = re.search(r'shortcuts = List.of\(([\d, ]+)\)', layout)[1].split(',')
for i, key in enumerate(shortcuts):
    builtin('main', 22 - len(shortcuts)//2 + i, **main[int(key)])
buttons('main', (2, '服务器公告', 'bulletin', '/bulletin'), (4, '当前活动', 'current', '/bulletin current'),
        (6, '服务器新闻', 'news', '/news', 'news_panel'), (26, '小游戏中心', 'arcade', '/arcade'),
        (45, '管理员菜单', 'admin', '/admin-menu', 'player_command', 'admin-menu.use'),
        (51, '新年活动 · 活动商店', 'festival', '/newyear shop'), (52, '我的称号', 'titles', '/newyear titles'),
        (53, '菜单音效', '@sound'))
hub = java.split('private List<MenuButton> hubButtons')[1].split('return list;')[0]
for key, title, marker in [('economy', '交易与经济', 'case "economy"'), ('community', '玩法与社区', 'case "community"'),
                            ('world', '探索与资讯', 'default')]:
    page(key, title, 'main', cmd='/menu ' + key, note='按权限过滤后每行居中排 7 项，每页最多 28 项。图中为完整权限下的参考槽位，调整时保留权限过滤。')
    chunk = hub.split(marker + ' -> {')[1].split('\n\t\t\t}')[0]
    matches = re.findall(r'list.add\(b\(Material\.(\w+), "([^"]+)", "[^"]*",\s*"([^"]+)", "([^"]*)", "([^"]*)"\)\);', chunk)
    assert matches and len(matches) == chunk.count('list.add(')
    for i, (material, name, action, value, permission) in enumerate(matches):
        row = i // 7
        width = min(7, len(matches) - 7*row)
        slot = (row + (2 if len(matches) <= 14 else 1))*9 + (9-width)//2 + i%7
        builtin(key, slot, name, action, value, permission, material)

# The Java views below are reviewed navigation templates. A None slot represents
# variable content, conditional positions, or a group of equivalent actions.
for key, title, source, cmd in [
        ('shop', '系统商店', 'ShopGui', '/shop'), ('market', '玩家市场', 'MarketGui', '/market'),
        ('order', '收购订单', 'OrderGui', '/order'), ('auction', '拍卖行', 'AuctionGui', '/auction'),
        ('bank', '建材银行', 'BankGui', '/bank'), ('mail', '邮箱', 'MailGui', '/mail'),
        ('trade', '直接交易', 'TradeGui', '/trade'), ('baltop', '余额排行', 'LeaderboardGui', '/baltop')]:
    page(key, title, 'economy', 'economy/' + source, cmd)
page('categories', '更多分类', 'shop', 'economy/ShopGui')
page('goods', '商品列表', '*', 'economy/ShopGui', note='保留来源分类或搜索条件及页码。')
page('item', '商品详情', 'goods', 'economy/ShopGui')
page('sell', '批量回收', 'shop', 'economy/ShopSellGui', nav=(38, 42))
categories = yaml.safe_load(read(PLUGINS / 'economy/src/main/resources/goods.yml'))['categories']
for i, category in enumerate(list(categories.values())[:6]):
    link('shop', 10+i, category['display'], 'goods', material=category['icon'], note='按商品配置顺序动态生成。')
buttons('shop', (16, '更多分类', 'categories'),
        (28, '批量回收', 'sell'), (29, '出售手持物品', '@出售'), (33, '搜索商品', 'goods', '', '聊天输入关键词'))
buttons('categories', (None, '选择分类', 'goods'))
buttons('goods', (None, '选择商品', 'item'))
buttons('sell', (40, '一键全部出售', '@出售'))
for i, qty in enumerate(['1', '16', '64']):
    link('item', 20+i, '购买 × ' + qty, action='购买')
    link('item', 29+i, '出售 × ' + (qty if i < 2 else '全部'), action='可回收时出售')
for key, title, source, mine, create, actions in [
        ('market', '挂单', 'MarketGui', '我的挂单', '上架主手物品', [(20, '购买 1'), (21, '购买 16'), (22, '购买 64'), (23, '购买全部'), (31, '下架挂单')]),
        ('auction', '拍品', 'AuctionGui', '我的拍卖', '上拍主手物品', [(20, '出价'), (22, '一口价购买'), (31, '撤拍')]),
        ('order', '收购', 'OrderGui', '我的收购', '发布收购', [(20, '交付 1'), (21, '交付 16'), (22, '交付全部'), (31, '取消订单')])]:
    page(key+'Detail', title+'详情', key, 'economy/'+source)
    page(key+'Create', title+'数量', key, 'economy/'+source, nav=(None, None))
    buttons(key, (None, '选择'+title, key+'Detail'), (46, mine, '@筛选自己的条目'),
            (50, create, key+'Create', '', '聊天输入价格'))
    for slot, label in actions:
        link(key+'Detail', slot, label, action=label)
    link(key+'Create', None, '选择数量并提交', action='提交')
buttons('market', (48, '搜索挂单', '@聊天输入关键词'))
page('picker', '选择物品求购', 'order', 'economy/OrderGui')
buttons('order', (48, '选择物品求购', 'picker'))
buttons('picker', (None, '选择物品', 'orderCreate', '', '聊天输入单价'))
page('deposit', '批量存入', 'bank', 'economy/BankDepositGui', nav=(38, 42))
page('withdraw', '建材兑换', 'bank', 'economy/BankGui')
buttons('bank', (22, '批量存入', 'deposit'), (None, '选择建材分类', 'withdraw'))
buttons('withdraw', (None, '选择建材兑换', '@兑换'))
buttons('deposit', (40, '确认存入', '@存入'))
buttons('mail', (None, '领取单件', '@领取'), (48, '全部领取', '@领取全部'))
buttons('trade', (None, '选择玩家 · 申请或接受', 'tradeSession'))
page('tradeSession', '交易会话', '*', 'economy/TradeSession', nav=(None, None), note='双方确认或取消，交易会话有独立的物品与关闭逻辑。')
buttons('tradeSession', (None, '确认或取消交易', '@会话操作'))
page('vault', '回收箱', 'economy')
buttons('vault', (20, '绑定容器', '/vault bind'), (22, '查看绑定信息', '/vault info'),
        (30, '解除绑定', 'unbind'), (32, '立即结算', '/vault settle'))
page('ecoAdmin', '经济管理', 'economy')
buttons('ecoAdmin', (13, '财政注入', '@promptTreasuryFund'), (15, '财政发放', '@promptTreasuryPay'),
        (29, '冻结', '@promptFreeze'), (33, '解冻', '@promptFreeze'), (37, '流水查询', '@promptAudit'), (53, '重新检测', '@刷新'))
page('afu', '阿福的铺子', 'economy', 'shopkeeper/ShopkeeperShopGui', rows=3, nav=(18, 22))
buttons('afu', (10, '我要买', 'afuList'), (12, '我要卖', 'afuList'), (14, '讨价还价', 'afuList'),
        (16, '向阿福推销', 'pitch'), (26, '我的背包', '/sk sell'))
for key, title, back in [('afuList', '阿福卖场 / 收购', 'afu'), ('afuItem', '报价详情', 'afuList'),
                         ('pitch', '推销物品', 'afu'), ('pitchQty', '推销数量', 'pitch'), ('pitchPrice', '推销价格', 'pitchQty')]:
    page(key, title, back, 'shopkeeper/ShopkeeperShopGui', nav=(None, None))
buttons('afuList', (None, '选择物品', 'afuItem'))
buttons('afuItem', (None, '直接成交', '@成交'), (None, '讨价还价', '@发起议价'))
buttons('pitch', (None, '选择物品', 'pitchQty'))
buttons('pitchQty', (None, '选择数量', 'pitchPrice'))
buttons('pitchPrice', (None, '提出报价', '@推销'))
for key, title, back in [('stocks', '虚拟公司交易所', 'economy'), ('company', '公司详情', 'stocks'),
                         ('stockTrade', '委托交易', 'company'), ('holding', '我的持仓', 'stocks'),
                         ('feed', '交易动态', 'stocks'), ('stockAdmin', '交易所管理', 'stocks'),
                         ('adminCompany', '公司管理', 'stockAdmin')]:
    page(key, title, back, 'stocks/StockGui', '/stock' if key == 'stocks' else '')
buttons('stocks', (None, '选择公司 · 20–24', 'company'), (38, '我的持仓', 'holding'), (40, '交易动态', 'feed'),
        (42, '领取分红', '@claim'), (44, '交易所管理', 'stockAdmin', '', '', 'stock.admin'))
buttons('holding', (None, '查看公司', 'company'), (40, '领取分红', '@claim'))
buttons('company', (11, '买入', 'stockTrade'), (13, '日 K 线', '@聊天展示'), (15, '卖出', 'stockTrade'))
for slot, n in zip((19, 20, 21, 23, 24, 25), (-10, -5, -1, 1, 5, 10)):
    link('stockTrade', slot, f'{n:+d} 股', action='stepTrade')
buttons('stockTrade', (30, '最大数量', '@最大值'), (34, '日 K 线', '@聊天展示'), (40, '确认交易', '@confirmTrade'))
buttons('stockAdmin', (None, '选择公司', 'adminCompany'))


page('hub', '主城大厅', 'community')
for slot, title, arg in [(20,'进入主城大厅',''), (22,'返回原位置',' back'), (24,'主城信息',' info'),
                         (29,'设置出生点',' setspawn'), (30,'跑酷挑战',' parkour'), (32,'岁华城导览',' visit'), (33,'结构自检',' check')]:
    link('hub', slot, title, cmd='/hub'+arg, permission='hub.admin' if slot in (29,33) else '')
link('hub', 31, '重建大厅', 'rebuild', permission='hub.admin')
page('homes', '我的家园', 'community')
page('home', '家园详情', 'homes')
buttons('homes', (None, '选择家园', 'home'), (48, '新增家园', '/sethome {name}'), (50, '返回死亡点', '/deathpoint'))
buttons('home', (20, '传送到家园', '/home {name}'), (22, '更新位置', 'updateHome'), (24, '删除家园', 'deleteHome'))
page('ride', '玩家骑乘', 'community')
buttons('ride', (None, '选择玩家', '/ride {player}'), (48, '下来', '/ride off'))
page('train', '我的列车', 'community')
page('line', '列车详情', 'train')
page('routes', '选择路线', 'line')
buttons('train', (None, '选择列车', 'line'), (48, '登记身旁的列车', '/train line create {name}'))
buttons('line', (20, '出发或停止', '@切换运行'), (22, '选择路线', 'routes'), (24, '调整间距', '@nextSpacing'), (40, '删除列车登记', 'deleteLine'))
buttons('routes', (None, '绑定路线', '@绑定'), (50, '解绑路线', '@解绑'))
for key, title, back, command in [('unbind','解除绑定','vault','/vault unbind'), ('rebuild','重建大厅','hub','/hub build'),
                                  ('updateHome','更新位置','home','/sethome {name}'), ('deleteHome','删除家园','home','/delhome {name}'),
                                  ('deleteLine','删除列车登记','line','@删除登记')]:
    page(key, '确认'+title, back)
    buttons(key, (20, '取消并返回', '@取消'), (24, '确认'+title, command))
page('cosmetic', '装备外观', 'community', 'cosmetic/CosmeticGui', '/cosmetic', nav=(None, 53))
buttons('cosmetic', (None, '选择部位 · 装备或取下', '@外观操作'))
page('tpa', '申请传送', 'community', 'tpa/TpaGui', '/tpa')
page('tpaHome', '选择对方家园', 'tpa', 'tpa/TpaGui')
buttons('tpa', (None, '选择玩家 · 普通模式', '@发起传送'), (None, '选择玩家 · 家园模式', 'tpaHome'),
        (48, '切换模式', '@切换模式'), (50, '接受申请', '@接受'), (52, '拒绝申请', '@拒绝'))
buttons('tpaHome', (None, '选择家园', '@发送申请'))
page('games', '金币游艺', 'community', 'minigames/GamesGui', '/games')
for slot, key, name in [(20, 'blackjack', '21 点'), (22, 'wheel', '幸运转盘'), (24, 'slots', '老虎机')]:
    page(key, name, 'games', 'minigames/GamesGui')
    link('games', slot, name, key)
    buttons(key, (20, '注额 −1', '@减少'), (22, '开始', '@开始游戏'), (24, '注额 +1', '@增加'))
buttons('blackjack', (38, '要牌', '@要牌'), (40, '停牌', '@停牌'), (42, '加倍', '@加倍'))
page('alerts', '低血量提示音', 'world')
buttons('alerts', (20,'切换开关','/lowhp toggle'), (22,'试听一次','/lowhp test'), (24,'停止播放','/lowhp stop'),
        (30,'查看状态','/lowhp status'), (32,'重新获取资源包','/lowhp pack','','lowhp.admin'))
page('plugins', '插件列表', 'world')
page('help', '服务器帮助', 'world')
buttons('help', (20,'交易与经济','economy'), (22,'玩法与社区','community'), (24,'探索与资讯','world'),
        (30,'睡眠投票状态','/sleepvote status'), (32,'山羊角列表','/goathorn list'))
page('mega', '星际巨构', 'world', 'megastructures/MegaTeleportMenu', '/mega menu')
for slot, title, key in zip([20,22,24,29,31,33], ['轨道环','核心尖塔','戴森球','电梯基座','电梯顶端','星际之门'],
                            ['ring','spire','dyson','elevator','top','gate']):
    link('mega', slot, title, cmd='/mega tp '+key)
for key, title, back in [('news','服务器新闻','world'), ('report','产量明细','news'), ('archive','往期周报','news'),
                         ('finance','财经新闻','news'), ('article','财经全文','finance')]:
    page(key, title, back, 'news/NewsGui', '/news' if key == 'news' else '')
buttons('news', (11,'我的 2026','/newyear report'), (13,'年终特刊','/newyear special'), (15,'岁华灯市','/newyear'),
        (20,'矿物开采','report'), (22,'财经新闻','finance'), (24,'农作物产量','report'), (30,'上一期','@上一期'),
        (32,'下一期','@下一期'), (38,'服务器公告','bulletin','/bulletin'), (40,'往期周报','archive'), (52,'发送周报','@聊天展示'))
buttons('finance', (None,'选择新闻','article'))
buttons('archive', (None,'选择周报','@切换周报'))
for key, title, back in [('cloud','云端机器','world'), ('workshop','工坊与验证进度','cloud'), ('patents','我的专利','cloud'),
                         ('patent','专利详情','patents'), ('calls','我的调用','cloud'), ('call','调用详情','calls'),
                         ('cloudHelp','帮助与说明','cloud'), ('verify','确认完工','workshop'), ('abandon','放弃设计','workshop'),
                         ('stopCall','确认停止调用','call'), ('deleteCall','确认删除调用','call')]:
    confirmation = key in ('verify','abandon','stopCall','deleteCall')
    page(key, title, back, 'cloudmachine/CloudViewModel', nav=(24 if confirmation else 45,53))
    if confirmation:
        link(key, 20, title, action='确认')
buttons('cloud', (20,'新建设计','@NEW_DESIGN'), (21,'继续设计','@CONTINUE_DESIGN'), (22,'工坊与验证进度','workshop'),
        (23,'我的专利','patents'), (24,'我的调用','calls'), (30,'帮助与说明','cloudHelp'), (32,'刷新状态','@REFRESH'))
buttons('workshop', (21,'完工并验证','verify'), (23,'放弃设计','abandon'))
buttons('patents', (None,'选择专利','patent'))
buttons('patent', (20,'申请独立调用','@PATENT_CALL'), (22,'查看只读档案','@PATENT_VIEW'))
buttons('calls', (None,'选择调用','call'))
buttons('call', (19,'投入库存','@CALL_STOCK'), (21,'取出产物','@CALL_TAKE'), (23,'暂停或继续','@CALL_PAUSE / CALL_RESUME'),
        (25,'停止调用','stopCall'), (38,'删除调用','deleteCall'))
for key, title, back, src, cmd in [
        ('bulletin','服务器公告','main','bulletin/Views','/bulletin'),
        ('post','公告详情','*','bulletin/Views',''), ('titles','我的称号','main','newyear/FestivalTitles','/newyear titles'),
        ('honors','年度荣誉','titles','newyear/FestivalTitles',''), ('festival','活动商店','main','newyear/FestivalShop','/newyear shop'),
        ('store','活动店铺','festival','newyear/FestivalShop',''), ('collection','我的收藏','festival','newyear/FestivalShop',''),
        ('exchange','确认兑换','store','newyear/FestivalShop',''), ('tokens','岁华通宝','*','newyear/FestivalShop',''),
        ('koi','锦鲤迎春','festival','newyear/KoiMenu','/newyear koi'), ('admin','管理员菜单','main','admin-menu/AdminMenuPlugin','/admin-menu'),
        ('arcade','小游戏中心','main','arcade/Views','/arcade'), ('play','游戏列表','arcade','arcade/Views',''),
        ('intro','玩法介绍','play','arcade/Views',''), ('rooms','房间列表','arcade','arcade/Views',''),
        ('room','房间详情','*','arcade/Views',''), ('invites','好友邀请','arcade','arcade/Views',''),
        ('stats','选择游戏查询','arcade','arcade/Views',''), ('score','战绩或排行','stats','arcade/Views','')]:
    page(key, title, back, src, cmd, nav=(45,53))
for slot, key, title in zip([11,13,15,29,31,33], ['current','next','guides','updates','rewards','history'],
                            ['正在进行','即将开启','玩法指南','更新公告','活动奖励','历史活动']):
    page(key, title, 'bulletin', 'bulletin/Views', '/bulletin current' if key == 'current' else '', nav=(45,53))
    link('bulletin', slot, title, key)
    link(key, None, '查看详情', 'post')
buttons('bulletin', (48,'普通提醒','@切换提醒'))
buttons('titles', (None,'佩戴称号','@佩戴'), (40,'年度荣誉','honors'), (49,'卸下称号','@卸下'))
buttons('festival', (None,'四家店铺 · 10 / 12 / 14 / 16','store'), (28,'锦鲤迎春','koi','/newyear koi'),
        (30,'我的收藏','collection'), (32,'瑞雪迎春','exchange'), (34,'锦鲤图鉴','album','/newyear koi book'),
        (38,'岁华通宝','tokens'), (40,'首次参与','@领取'), (42,'逛店礼','tokens'))
buttons('store', (None,'选择商品','exchange'), (38,'岁华通宝','tokens'), (42,'逛店礼','@领取'))
buttons('collection', (None,'查看店铺','store'))
buttons('exchange', (20,'支付通宝','@兑换'), (24,'取消兑换','@取消'))
buttons('tokens', (28,'猜灯谜','/newyear riddle'), (30,'新年抽签','/newyear fortune'), (32,'零点红包','/newyear midnight'),
        (34,'合影区','/newyear photo'), (38,'许愿树','/newyear wish'), (42,'锦鲤迎春','koi','/newyear koi'))
for slot, key, title in [(12,'album','锦鲤图鉴'), (14,'release','放生祈福'), (16,'fishing','垂钓记录'),
                         (20,'koiRank','五项排行榜'), (22,'koiHelp','玩法与概率')]:
    page(key, title, 'koi', 'newyear/KoiMenu', nav=(45,53))
    link('koi', slot, title, key)
buttons('koi', (10,'领取钓竿','@领取'), (24,'活动商店','festival','/newyear shop'))
page('releaseConfirm','确认放生','release','newyear/KoiMenu',nav=(45,53))
buttons('release', (None,'选择一条锦鲤','releaseConfirm'))
buttons('releaseConfirm', (20,'确认放生','@高稀有度需再次确认'), (31,'确认永久放生','@二次确认'), (24,'保留收藏','@取消'))
buttons('admin', (3,'活动与典礼管理','ceremony','/ceremony'), (5,'集体传送管理','gather','/ceremony gather'), (20,'世界与维度管理','/arcade worlds'),
        (22,'活动商店与通宝管理','/newyear admin'), (24,'活动公告管理','/bulletin admin'), (28,'主城自检','/hub check'),
        (30,'商业街状态','/bazaar status'), (32,'经济自检','/eco doctor'), (34,'巨构自检','/mega check'),
        (38,'小游戏管理','/arcade admin'), (40,'锦鲤活动管理','/newyear koi admin'))
page('ceremony','活动与典礼管理','admin','ceremony/Desk','/ceremony',nav=(45,53),note='管理员视图。普通玩家使用同一指令进入年度荣誉盛典。')
page('guest','年度荣誉盛典','ceremony','ceremony/Desk','/ceremony guest',nav=(45,53),note='仅管理员显示返回典礼管理的箭头，普通玩家只有关闭。')
page('gather','常驻队伍','admin','ceremony/Travel','/ceremony gather',nav=(45,53))
page('team','典礼队伍','ceremony','ceremony/Travel','/ceremony team',nav=(45,53))
page('vote','匿名投票','guest','ceremony/Travel',nav=(45,53))
for parent in ['gather','team']:
    buttons(parent, (10,'全服邀请','@确认后邀请'), (11,'全员到我身边','@集体传送'), (12,'勾选在线玩家','@选择玩家'),
            (13,'选中玩家到我身边','@传送'), (14,'加入队伍','@入队'), (15,'移除队员','@移除'), (16,'加入自己','@加入'))
desk = read(ROOT / resolve('ceremony/Desk'))
items = re.search(r'String\[\] MENU=\{(.*?)\};', desk)[1]
for i, name in enumerate(re.findall(r'"([^"]+)"', items)):
    link('ceremony', 11+9*(i//5)+i%5, name, 'team' if i in (8,9) else '', action=f'Desk.go({i})')
buttons('ceremony', (4,'管理活动','@events'), (38,'玩家入口','guest'), (42,'场次与主持人','@events / drill'))
buttons('guest', (19,'前往会场','@加入'), (20,'参与匿名投票','vote'), (21,'荣誉殿堂','@history'), (22,'领取荣誉','@领取'),
        (23,'佩戴永久称号','titles','/newyear titles'), (24,'返回出发地','@返回'), (25,'退出队伍','@退出'),
        (30,'年度报告','/newyear report'), (31,'年终特刊','/newyear special'), (32,'服务器新闻','news','/news'), (40,'个人音乐设置','/newyear music'))
buttons('vote', (None,'选择候选人','@投票'), (49,'弃权','@弃权'))
buttons('arcade', (10,'全部游戏','play'), (12,'当前开放','play'), (14,'等待中的房间','rooms'), (16,'进行中的对局','rooms'),
        (20,'创建房间','play'), (22,'我的房间','room'), (24,'好友邀请','invites'), (29,'我的游戏记录','stats'),
        (31,'游戏排行榜','stats'), (33,'玩法帮助','play'), (49,'金币游艺','games','/games'))
buttons('play', (None,'选择游戏','intro'))
buttons('rooms', (None,'选择房间','room'))
buttons('stats', (None,'选择游戏','score'))
page('bazaar', '商业街摊位', 'economy', 'bazaar/BazaarMenu', rows=3, nav=(18,22), note='独立入口 · 由场景中的摊位触发。')
buttons('bazaar', (None,'选择摊位交易','@BazaarDeal'))
sizes = {'shop':5, 'item':5, 'marketDetail':5, 'marketCreate':3, 'auctionCreate':3,
         'orderCreate':3, 'afuItem':5, 'pitchPrice':5, 'pitchQty':4}
for p in pages:
    k = p['id']
    if k in sizes or k in ('afuList','pitch'):
        p['rows'] = sizes.get(k, 6)
        start = (p['rows']-1)*9
        p['backSlot'], p['closeSlot'] = ((26,None) if k == 'orderCreate' else
            (start, start + (8 if k in ('afuItem','pitchPrice','pitchQty') else 4)))

data = dict(pages=pages, links=links, commands=commands, sources=sources)
dump = json.dumps(data, ensure_ascii=False, separators=(',', ':'))
data['revision'] = hashlib.sha256(dump.encode()).hexdigest()[:12]
result = '// Generated by generate.py. Edit the generator, not this file.\nconst CATALOG = ' + json.dumps(
    data, ensure_ascii=False, separators=(',', ':')).replace('},{', '},\n{') + ';\n'
output = HERE / 'catalog.js'
if '--check' in sys.argv:
    if result != output.read_text(encoding='utf-8'):
        sys.exit('Catalog has changed. Review routes and run generate.py.')
else:
    output.write_text(result, encoding='utf-8', newline='\n')
print(data['revision'], len(pages), 'pages,', len(links), 'links,', len(commands), 'commands')
