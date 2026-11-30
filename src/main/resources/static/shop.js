/* 用户端：商品 → 加购 → 下单 → 支付 → 自提码，原生 JS */
const state = { token: localStorage.getItem('fm_token') || '', categoryId: null };
const $ = (s) => document.querySelector(s);
const $$ = (s) => document.querySelectorAll(s);

async function api(path, options = {}) {
    const headers = { 'Content-Type': 'application/json', ...(options.headers || {}) };
    if (state.token) headers['Authorization'] = 'Bearer ' + state.token;
    const res = await fetch(path, { ...options, headers });
    const text = await res.text();
    let body; try { body = text ? JSON.parse(text) : {}; } catch { body = { message: text }; }
    if (res.status === 401) { logout(); throw new Error('登录已过期'); }
    if (body.code !== undefined && body.code !== 0) throw new Error(body.message || ('错误码 ' + body.code));
    return body.data;
}

/* ---------- 登录 ---------- */
async function login() {
    try {
        const d = await api('/api/c/auth/login', {
            method: 'POST',
            body: JSON.stringify({ phone: $('#phone').value.trim(), password: $('#password').value })
        });
        state.token = d.token;
        localStorage.setItem('fm_token', d.token);
        $('#whoami').textContent = d.nickname + ' / ' + d.phone;
        $('#login-panel').hidden = true;
        $('#app').hidden = false;
        $('#btn-logout').hidden = false;
        await Promise.all([loadCategories(), loadProducts(), loadPoints(), loadCart()]);
    } catch (e) { $('#login-msg').textContent = e.message; }
}

function logout() {
    state.token = '';
    localStorage.removeItem('fm_token');
    location.reload();
}

/* ---------- 商品 ---------- */
async function loadCategories() {
    const list = await api('/api/c/categories');
    const parents = list.filter(c => c.parentId === 0);
    const box = $('#cats');
    box.innerHTML = `<button class="ghost" onclick="pickCategory(null)">全部</button>` +
        parents.map(c => `<button class="ghost" onclick="pickCategory(${c.id})">${c.name}</button>`).join('');
}

function pickCategory(id) {
    state.categoryId = id;
    loadProducts();
}

async function loadProducts() {
    const q = state.categoryId ? '?categoryId=' + state.categoryId : '';
    const list = await api('/api/c/products' + q);
    $('#goods').innerHTML = list.map(p => `
        <div class="good ${p.availableQty > 0 ? '' : 'soldout'}">
            <div class="name">${p.spuName}</div>
            <div class="meta">${p.skuName} · 约${p.estWeightG}g · ${p.categoryName}</div>
            <div class="price">￥${(p.priceCent / 100).toFixed(2)}</div>
            <div class="meta">可售 ${p.availableQty}</div>
            <div class="row2">
                <span class="muted">${p.availableQty > 0 ? '' : '已售罄'}</span>
                <button ${p.availableQty > 0 ? '' : 'disabled'} onclick="addToCart(${p.skuId})">加入购物车</button>
            </div>
        </div>`).join('') || '<p class="muted">暂无商品</p>';
}

async function addToCart(skuId) {
    await api('/api/c/cart/items', { method: 'POST', body: JSON.stringify({ skuId, quantity: 1 }) });
    loadCart();
}

/* ---------- 购物车 ---------- */
async function loadCart() {
    const list = await api('/api/c/cart');
    $('#cart-count').textContent = list.length ? '(' + list.length + ')' : '';
    const tb = $('#table-cart tbody');
    tb.innerHTML = list.map(i => `
        <tr>
            <td>${i.skuName}</td>
            <td>${i.priceCent}</td>
            <td>${i.quantity}</td>
            <td>${i.amountCent}</td>
            <td>
                <button class="ghost" onclick="changeQty(${i.skuId}, ${i.quantity - 1})">-</button>
                <button class="ghost" onclick="changeQty(${i.skuId}, ${i.quantity + 1})">+</button>
                <button class="ghost" onclick="removeItem(${i.skuId})">删除</button>
            </td>
        </tr>`).join('') || '<tr><td colspan="5" class="muted">购物车是空的</td></tr>';
    $('#cart-total').textContent = list.reduce((s, i) => s + i.amountCent, 0);
}

async function changeQty(skuId, qty) {
    await api('/api/c/cart/items/' + skuId, { method: 'PUT', body: JSON.stringify({ quantity: qty }) });
    loadCart();
}

async function removeItem(skuId) {
    await api('/api/c/cart/items/' + skuId, { method: 'DELETE' });
    loadCart();
}

async function loadPoints() {
    const list = await api('/api/c/points');
    $('#point-select').innerHTML = list.map(p => `<option value="${p.id}">${p.name}</option>`).join('');
}

/* ---------- 下单（两步：① 提交 → ② 再提交验幂等 → ③ 支付）---------- */
let pending = null;   // { requestId, itemsKey, orderNo }
let busy = false;     // 同步防连点：JS 单线程，函数入口处同步置位，await 之后才放开

function msg(text, ok = true) {
    const el = $('#checkout-msg');
    el.textContent = text;
    el.className = ok ? 'ok' : 'err';
}

function setButtonsBusy(on) {
    ['#btn-checkout', '#btn-resubmit', '#btn-pay'].forEach(sel => {
        const b = $(sel);
        if (b) b.disabled = on;
    });
}

function setCheckoutState(state) {
    const busyState = state === 'pending';
    $('#btn-checkout').hidden = busyState;
    $('#btn-resubmit').hidden = !busyState;
    $('#btn-pay').hidden = !busyState;
    $('#idem-hint').hidden = !busyState;
}

/**
 * ① 提交订单。
 * <p>幂等键在**任何 await 之前**同步生成：快速连点时第一次就把键定下来，
 * 后面的调用即使绕过了 busy 判断，也会复用同一个键，后端按 requestId 返回原单。
 */
async function submitOrder() {
    if (busy) return;
    busy = true;
    if (!pending) pending = { requestId: crypto.randomUUID() };
    setButtonsBusy(true);
    try {
        const cart = await api('/api/c/cart');
        if (!cart.length) { msg('购物车是空的', false); return; }
        const items = cart.map(i => ({ skuId: i.skuId, quantity: i.quantity }));
        const pointId = Number($('#point-select').value);
        const key = JSON.stringify(items);

        if (pending.itemsKey && pending.itemsKey !== key) {
            // 购物车变了 → 换新幂等键，否则会被后端判成"同 key 不同参数"
            pending = { requestId: crypto.randomUUID() };
        }
        pending.itemsKey = key;

        const order = await api('/api/c/orders', {
            method: 'POST',
            body: JSON.stringify({ pointId, requestId: pending.requestId, items })
        });
        pending.orderNo = order.orderNo;
        $('#idem-key').textContent = pending.requestId;
        setCheckoutState('pending');

        msg(order.repeated
            ? `幂等生效 ✅ 重复提交没有新建订单，返回的还是 ${order.orderNo}（应付 ${order.payAmountCent} 分）`
            : `下单成功 ${order.orderNo}，应付 ${order.payAmountCent} 分。点「再提交一次」可以验证幂等`);
        loadOrders();
    } catch (e) {
        msg('提交失败：' + e.message, false);
    } finally {
        busy = false;
        setButtonsBusy(false);
    }
}

/** ② 用同一个幂等键再提交一次：参数没变应该返回原单，参数变了应该被 40001 拒绝 */
async function resubmitOrder() {
    if (busy) return;
    if (!pending) { msg('先提交一次订单', false); return; }
    busy = true;
    setButtonsBusy(true);
    try {
        const cart = await api('/api/c/cart');
        const items = cart.map(i => ({ skuId: i.skuId, quantity: i.quantity }));
        const pointId = Number($('#point-select').value);
        const order = await api('/api/c/orders', {
            method: 'POST',
            body: JSON.stringify({ pointId, requestId: pending.requestId, items })
        });
        msg(`幂等生效 ✅ 同参数重复提交 → 返回同一张订单 ${order.orderNo}（没有新建）`);
        pending.orderNo = order.orderNo;
    } catch (e) {
        msg('被幂等拦截 ✅ ' + e.message + '（同一个 requestId 换了参数，系统拒绝执行）', false);
    } finally {
        busy = false;
        setButtonsBusy(false);
    }
}

/**
 * ③ 支付。
 * <p>连点风险：会并发发起多张支付单 + 多次回调。
 * 前端这里防连点；后端 create 用订单行锁串行化，callback 对同一 payNo 是幂等的
 * （条件更新 INIT→SUCCESS，抢不到就直接返回），所以钱不会重复扣。
 */
async function payOrder() {
    if (busy) return;
    if (!pending || !pending.orderNo) { msg('还没有待支付的订单', false); return; }
    busy = true;
    setButtonsBusy(true);
    const orderNo = pending.orderNo;
    try {
        const pay = await api('/api/c/pay/' + orderNo, { method: 'POST' });
        await api('/api/c/pay/callback/MOCK', {
            method: 'POST',
            body: JSON.stringify({ payNo: pay.payNo, tradeNo: 'txn-' + Date.now() })
        });
        msg(`支付成功 ✅ ${orderNo}`);
        // 支付完再清购物车：这样"重复提交"期间购物车还在，能真实复现
        const cart = await api('/api/c/cart');
        for (const i of cart) await api('/api/c/cart/items/' + i.skuId, { method: 'DELETE' });
        pending = null;
        setCheckoutState('idle');
        loadCart(); loadProducts(); loadOrders();
    } catch (e) {
        msg('支付失败：' + e.message, false);
    } finally {
        busy = false;
        setButtonsBusy(false);
    }
}

/* ---------- 订单 ---------- */
function yuan(cent) {
    return ((cent || 0) / 100).toFixed(2);
}

const ITEM_STATUS_CN = {
    NORMAL: '正常', SHORTAGE: '缺货退款', TO_SUBSTITUTE: '待确认替换', SUBSTITUTED: '已替换'
};

async function loadOrders() {
    const list = await api('/api/c/orders');
    loadShortage();
    const tb = $('#table-orders tbody');
    tb.innerHTML = list.map(o => `
        <tr>
            <td>${o.orderNo}</td>
            <td><span class="badge ${o.status}">${STATUS_CN[o.status] || o.status}</span></td>
            <td>${o.salesDate || ''}</td>
            <td>${yuan(o.payAmountCent)}</td>
            <td>
                <button class="ghost" onclick="showDetail('${o.orderNo}')">详情</button>
                ${o.status === 'ARRIVED' ? `<button onclick="showPickup('${o.orderNo}')">自提码</button>` : ''}
            </td>
        </tr>`).join('') || '<tr><td colspan="5" class="muted">还没有订单</td></tr>';
}

const STATUS_CN = {
    PENDING_PAY: '待支付', PAID: '已支付', SORTING: '分拣中', SORTED: '已分拣',
    DELIVERING: '配送中', ARRIVED: '待自提', COMPLETED: '已完成',
    PARTIAL_COMPLETED: '部分完成', CANCELLED: '已取消', REFUNDING: '退款中'
};

async function showDetail(orderNo) {
    const o = await api('/api/c/orders/' + orderNo);
    const box = $('#order-detail');
    box.hidden = false;
    const rows = o.items.map(i => {
        const name = i.substituteName
            ? `${i.skuName}<br><span class="sub">已换成 <b>${i.substituteName}</b></span>`
            : i.skuName;
        const weight = i.actualWeightG
            ? `${i.estWeightG || 0} / <b>${i.actualWeightG}</b>`
            : (i.estWeightG ? `${i.estWeightG}` : '-');
        return `<tr>
            <td>${name}</td>
            <td>${i.quantity}</td>
            <td>${yuan(i.unitPriceCent)}</td>
            <td>${yuan(i.itemAmountCent)}</td>
            <td>${weight}</td>
            <td><span class="badge ${i.status}">${ITEM_STATUS_CN[i.status] || i.status}</span></td>
            <td>${i.refundCent ? yuan(i.refundCent) : '-'}</td>
        </tr>`;
    }).join('');
    box.innerHTML = `
        <div class="detail-head">
            <div class="detail-title">
                <b>${o.orderNo}</b>
                <span class="badge ${o.status}">${o.statusCn || STATUS_CN[o.status] || o.status}</span>
            </div>
            <div class="muted">履约日 ${o.salesDate} ｜ 下单 ${(o.createdAt || '').replace('T', ' ')} ｜ 支付 ${(o.payTime || '-').replace('T', ' ')}</div>
        </div>
        <table class="detail-table">
            <thead><tr><th>商品</th><th>数量</th><th>单价(元)</th><th>金额(元)</th><th>标称/实称(g)</th><th>状态</th><th>退款(元)</th></tr></thead>
            <tbody>${rows}</tbody>
        </table>
        <div class="detail-foot">
            应付 <b>${yuan(o.payAmountCent)}</b> 元
            ｜ 已退 <b class="refund">${yuan(o.refundAmountCent)}</b> 元
        </div>
        ${canAfterSale(o) ? `
        <div class="row" style="text-align:left;margin-top:10px">
            <button class="ghost"
                    onclick="applyAfterSale('${o.orderNo}', ${o.payAmountCent || 0}, ${o.refundAmountCent || 0})">申请售后</button>
            <span class="muted">收到货有问题（压坏 / 缺斤 / 没收到）可以申请，最多能退
                ${yuan((o.payAmountCent || 0) - (o.refundAmountCent || 0))} 元</span>
        </div>` : ''}`;
}

/* ---------- 缺货待处理：换货 / 明天补发 / 退款 ---------- */
async function loadShortage() {
    const box = $('#shortage-box');
    const list = $('#shortage-list');
    if (!box || !list) return;
    try {
        const rows = await api('/api/c/shortage');
        if (!rows.length) { box.hidden = true; return; }
        box.hidden = false;
        list.innerHTML = rows.map(r => {
            if (r.reshipped) {
                return `
            <div class="shortage-item">
                <div class="shortage-title">
                    <b>${r.skuName} × ${r.quantity}</b>
                    <span class="muted">订单 ${r.orderNo} ｜ 已安排补发</span>
                </div>
                <div class="muted">补发货还没送到。等不及的话可以取消补发，按原价 ${yuan(r.amountCent)} 元退给你。</div>
                <div class="row">
                    <button class="ghost" onclick="cancelReship(${r.itemId})">不等了，退款</button>
                </div>
            </div>`;
            }
            const opts = r.candidates.map(c =>
                `<option value="${c.skuId}" data-avail="${c.availableQty}">${c.skuName} · ${yuan(c.priceCent)}元 · 可换${c.availableQty}件</option>`).join('');
            const maxQty = r.candidates.length
                ? Math.max(1, Math.min(r.candidates[0].availableQty, r.quantity)) : r.quantity;
            return `
            <div class="shortage-item">
                <div class="shortage-title">
                    <b>${r.skuName} × ${r.quantity}</b>
                    <span class="muted">订单 ${r.orderNo} ｜ 最多退 ${yuan(r.amountCent)} 元</span>
                </div>
                <div class="muted">请在 ${(r.deadline || '').replace('T', ' ').slice(0, 16)} 前选择，超时自动退款</div>
                ${r.candidates.length
                    ? `<div class="row">换货（<b>今天这批就送，不用等明天</b>）：
                           <select id="sc-${r.itemId}" onchange="syncShortageQty(${r.itemId})">${opts}</select>
                           件数 <input id="scq-${r.itemId}" type="number" min="1" max="${maxQty}" value="${maxQty}" style="width:70px">
                           <button onclick="chooseSubstitute(${r.itemId})">换这个</button>
                       </div>
                       <div class="muted">换的是今天同品类里「已到货 − 已卖出」的余量，所以通常只能换 1–3 件；
                           想要原来那件就选下面的「明天补发」。</div>`
                    : '<div class="muted">今天同品类已经没有余量可换了；想要原来那件可以选「明天补发」。</div>'}
                <div class="row">
                    ${r.canReship
                        ? `<button class="ghost" onclick="chooseReship(${r.itemId})">明天补发</button>`
                        : '<span class="muted">已补发过一次，不能再补</span>'}
                    <button class="ghost" onclick="chooseRefund(${r.itemId})">直接退款</button>
                </div>
            </div>`;
        }).join('');
    } catch (e) {
        box.hidden = true;
    }
}

/** 换了个替代品，件数上限跟着变 */
function syncShortageQty(itemId) {
    const sel = $('#sc-' + itemId);
    const inp = $('#scq-' + itemId);
    if (!sel || !inp) return;
    const opt = sel.selectedOptions && sel.selectedOptions[0];
    const avail = Number((opt && opt.dataset.avail) || 1);
    const max = Math.max(1, Math.min(avail, r0(inp.max)));
    inp.max = max;
    inp.value = max;
}

function r0(v) { const n = Number(v); return Number.isFinite(n) && n > 0 ? n : 1; }

async function chooseSubstitute(itemId) {
    const sel = $('#sc-' + itemId);
    const qty = Number(($('#scq-' + itemId) || {}).value || 0);
    if (!sel || !sel.value) { alert('没有可换的商品'); return; }
    try {
        const r = await api(`/api/c/shortage/${itemId}/choose?choice=SUBSTITUTE&substituteSkuId=${sel.value}`
            + (qty > 0 ? '&qty=' + qty : ''), { method: 'POST' });
        let msg = `已换成 ${r.substituteName}，共 ${r.substituteQty} 件`;
        if (r.diffRefundCent > 0) msg += `，差价 ${yuan(r.diffRefundCent)} 元会退给你`;
        if (r.remainderQty > 0) msg += `；剩下 ${r.remainderQty} 件换不了，已按原价退款 ${yuan(r.remainderRefundCent)} 元`;
        alert(msg);
        loadShortage(); loadOrders();
    } catch (e) { alert('换货失败：' + e.message); }
}

/** 取消补发：作废补发单，钱在原单上退回来 */
async function cancelReship(itemId) {
    if (!confirm('取消补发，按原价把钱退给你？')) return;
    try {
        const r = await api(`/api/c/shortage/${itemId}/choose?choice=CANCEL_RESHIP`, { method: 'POST' });
        alert(r.message || '已取消补发');
        loadShortage(); loadOrders();
    } catch (e) { alert('取消失败：' + e.message); }
}

async function chooseReship(itemId) {
    if (!confirm('明天再给你送一次（不再收费），确定吗？\n如果明天又缺货，就只能退款了。')) return;
    try {
        const r = await api(`/api/c/shortage/${itemId}/choose?choice=RESHIP`, { method: 'POST' });
        alert(r.message || '已安排补发');
        loadShortage(); loadOrders();
    } catch (e) { alert('补发失败：' + e.message); }
}

async function chooseRefund(itemId) {
    if (!confirm('这一件直接退款，不再补发也不再换货，确定吗？')) return;
    try {
        const r = await api(`/api/c/shortage/${itemId}/choose?choice=REFUND`, { method: 'POST' });
        alert(`已按缺货退款 ${yuan(r.refundCent)} 元`);
        loadShortage(); loadOrders();
    } catch (e) { alert('退款失败：' + e.message); }
}

/** 只有拿到货之后才谈得上售后 */
function canAfterSale(o) {
    return ['ARRIVED', 'COMPLETED', 'PARTIAL_COMPLETED'].includes(o.status);}

const AS_STATUS_CN = { INIT: '待审核', PROCESSING: '已通过', REJECTED: '已驳回' };
const AS_TYPE_CN = { QUALITY: '质量问题', REFUND: '仅退款', SUBSTITUTE: '想换货' };

/**
 * 申请售后：类型 → 原因 → 金额。
 * 金额默认填「实付 − 已退」，但后端还会再校验一次，防止多退。
 *
 * 防连点：这里用一个同步变量挡住重复点击，后端还会用幂等键 + 5 秒闸门再挡一次
 * （前端只能挡住本页面的连点，刷新页面、多开标签页挡不住）。
 */
let asSubmitting = false;
async function applyAfterSale(orderNo, payCent, refundedCent) {
    if (asSubmitting) {
        alert('上一张售后单还在提交，请稍等');
        return;
    }
    const refundable = Math.max(payCent - refundedCent, 0);
    if (refundable <= 0) {
        alert('这单已经全额退过了，不能再申请售后');
        return;
    }
    const t = prompt('售后类型：1=质量问题  2=仅退款  3=想换货', '1');
    if (t === null) return;
    const type = t === '2' ? 'REFUND' : (t === '3' ? 'SUBSTITUTE' : 'QUALITY');
    const reason = prompt('简单描述一下问题（运营会看）', '草莓有一半压坏了');
    if (!reason) return;
    const amt = prompt(`申请退款金额（分），最多 ${refundable}`, String(refundable));
    if (amt === null) return;

    // 一次提交动作一个 requestId；服务端也会用业务内容算摘要，不传同样能防重
    const requestId = 'as-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10);
    asSubmitting = true;
    try {
        const r = await api('/api/c/after-sales', {
            method: 'POST',
            body: JSON.stringify({ orderNo, type, reason, amountCent: Number(amt), requestId })
        });
        alert(`已提交售后单 ${r.asNo}\n运营审核通过后会自动退款，可以在「我的售后」看进度。`);
        loadOrders();
    } catch (e) {
        alert('提交失败：' + e.message);
    } finally {
        asSubmitting = false;
    }
}

/** 我的售后：提交过的单子和处理结果 */
async function loadMyAfterSales() {
    const box = $('#order-detail');
    box.hidden = false;
    try {
        const list = await api('/api/c/after-sales');
        const rows = list.map(a => `
            <tr>
                <td>${a.asNo}</td>
                <td>${AS_TYPE_CN[a.asType] || a.asType}</td>
                <td>${a.reason}</td>
                <td>${yuan(a.amountCent)}</td>
                <td><span class="badge ${a.status}">${AS_STATUS_CN[a.status] || a.status}</span></td>
                <td>${a.handleRemark || '-'}</td>
            </tr>`).join('');
        box.innerHTML = `
            <div class="detail-head">
                <div class="detail-title"><b>我的售后</b></div>
                <div class="muted">审核通过后会自动生成退款单，60 秒内推进到账</div>
            </div>
            <table class="detail-table">
                <thead><tr><th>售后单</th><th>类型</th><th>原因</th><th>申请退款(元)</th><th>状态</th><th>处理说明</th></tr></thead>
                <tbody>${rows || '<tr><td colspan="6" class="muted">还没有提交过售后</td></tr>'}</tbody>
            </table>`;
    } catch (e) {
        box.innerHTML = `<p class="err">加载失败：${e.message}</p>`;
    }
}

async function showPickup(orderNo) {
    try {
        const d = await api('/api/c/orders/' + orderNo + '/pickup-code');
        $('#order-detail').hidden = false;
        $('#order-detail').innerHTML = `
            <div class="detail-head"><div class="detail-title"><b>自提码</b></div></div>
            <div class="pickup-code">${d.code}</div>
            <p class="muted">${d.expireSeconds} 秒内有效，到自提点出示给团长核销。</p>`;
    } catch (e) {
        $('#order-detail').hidden = false;
        $('#order-detail').innerHTML = `<p class="err">获取失败：${e.message}</p>`;
    }
}


/* ---------- AI 客服 ---------- */
let chatSessionId = null;

function appendChat(role, text) {
    const box = $('#chat-log');
    const div = document.createElement('div');
    div.style.margin = '6px 0';
    div.innerHTML = `<strong>${role === 'user' ? '我' : '客服'}：</strong>${text}`;
    box.appendChild(div);
    box.scrollTop = box.scrollHeight;
}

async function sendChat() {
    const input = $('#chat-input');
    const text = input.value.trim();
    if (!text) return;
    input.value = '';
    appendChat('user', text);
    try {
        if (!chatSessionId) {
            const s = await api('/api/c/ai/sessions', { method: 'POST' });
            chatSessionId = s.sessionId;
        }
        const r = await api(`/api/c/ai/sessions/${chatSessionId}/messages`, {
            method: 'POST', body: JSON.stringify({ content: text })
        });
        appendChat('ai', r.reply);
        $('#chat-tip').textContent = r.status === 'WAITING_HUMAN' ? '已为你转接人工客服' : `耗时 ${r.latencyMs} ms`;
    } catch (e) {
        appendChat('ai', '出错了：' + e.message);
    }
}

$('#btn-send').onclick = sendChat;
$('#chat-input').addEventListener('keydown', e => { if (e.key === 'Enter') sendChat(); });
/* ---------- 事件 ---------- */
$('#btn-login').onclick = login;
$('#btn-logout').onclick = logout;
$('#btn-checkout').onclick = submitOrder;
$('#btn-resubmit').onclick = resubmitOrder;
$('#btn-pay').onclick = payOrder;
$('#btn-refresh-orders').onclick = loadOrders;
$('#btn-my-aftersales').onclick = loadMyAfterSales;

$$('.tabbar button').forEach(b => {
    b.onclick = () => {
        $$('.tabbar button').forEach(x => x.classList.remove('active'));
        b.classList.add('active');
        $$('.panel').forEach(p => p.hidden = true);
        $(`[data-panel="${b.dataset.tab}"]`).hidden = false;
        if (b.dataset.tab === 'cart') loadCart();
        if (b.dataset.tab === 'orders') loadOrders();
        if (b.dataset.tab === 'shop') loadProducts();
        if (b.dataset.tab === 'chat') document.querySelector('#chat-tip').textContent = '';
    };
});

if (state.token) {
    $('#login-panel').hidden = true;
    $('#app').hidden = false;
    $('#btn-logout').hidden = false;
    Promise.all([loadCategories(), loadProducts(), loadPoints(), loadCart()]).catch(() => logout());
}
