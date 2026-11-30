/* 运营台：原生 JS + fetch，无框架、无构建 */
const state = { token: localStorage.getItem('fm_token') || '' };
const $ = (sel) => document.querySelector(sel);
const $$ = (sel) => document.querySelectorAll(sel);

/* ---------- 基础请求 ---------- */
async function api(path, options = {}) {
    const headers = { 'Content-Type': 'application/json', ...(options.headers || {}) };
    if (state.token) headers['Authorization'] = 'Bearer ' + state.token;
    const res = await fetch(path, { ...options, headers });
    const text = await res.text();
    let body;
    try { body = text ? JSON.parse(text) : {}; } catch { body = { message: text }; }
    if (res.status === 401) { logout(); throw new Error('登录已过期'); }
    if (body.code !== undefined && body.code !== 0) throw new Error(body.message || ('错误码 ' + body.code));
    return body.data;
}

/* ---------- 登录 ---------- */
async function login() {
    const phone = $('#phone').value.trim();
    const password = $('#password').value;
    try {
        const data = await api('/api/c/auth/login', {
            method: 'POST', body: JSON.stringify({ phone, password })
        });
        // 前端先拦一道（少一次 403 的困惑）；真正生效的是后端 SecurityConfig 的 hasRole("ADMIN")
        if (data.role !== 'ADMIN') {
            $('#login-msg').textContent = '该账号不是运营账号（role=' + (data.role || 'USER')
                + '），请用运营账号登录';
            return;
        }
        state.token = data.token;
        localStorage.setItem('fm_token', data.token);
        $('#whoami').textContent = data.nickname + ' / ' + data.phone + '（运营）';
        $('#login-panel').hidden = true;
        $('#app').hidden = false;
        $('#btn-logout').hidden = false;
        loadOrders();
    } catch (e) {
        $('#login-msg').textContent = e.message;
    }
}

function logout() {
    state.token = '';
    localStorage.removeItem('fm_token');
    $('#login-panel').hidden = false;
    $('#app').hidden = true;
    $('#btn-logout').hidden = true;
    $('#whoami').textContent = '';
}

/* ---------- 订单（运营视角：所有用户） ---------- */
function yuan(cent) {
    return ((cent || 0) / 100).toFixed(2);
}

async function loadPointOptions() {
    const sel = $('#order-point');
    if (!sel || sel.dataset.loaded === '1') return;
    try {
        const points = await api('/api/c/points');
        sel.innerHTML = '<option value="">全部</option>' +
            points.map(p => `<option value="${p.id}">${p.name}</option>`).join('');
        sel.dataset.loaded = '1';
    } catch (e) {
        // 自提点列表拿不到不影响订单列表
    }
}

async function loadOrders() {
    await loadPointOptions();
    const tb = $('#table-orders tbody');
    const qs = new URLSearchParams();
    const date = $('#order-date').value;
    const pointId = $('#order-point').value;
    const status = $('#order-status').value;
    if (date) qs.set('salesDate', date);
    if (pointId) qs.set('pointId', pointId);
    if (status) qs.set('status', status);
    try {
        const list = await api('/api/admin/orders?' + qs.toString());
        tb.innerHTML = list.map(o => `
            <tr>
                <td>${o.orderNo}</td>
                <td><span class="status ${o.status}">${o.statusCn}</span></td>
                <td>${o.pointName || o.pointId}</td>
                <td>${o.userNickname || ''}<br><span class="muted">${o.userPhone || ''}</span></td>
                <td>${o.itemCount}</td>
                <td>${yuan(o.payAmountCent)}</td>
                <td>${(o.payTime || '').replace('T', ' ')}</td>
                <td><button onclick="showOrderDetail('${o.orderNo}')">详情</button></td>
            </tr>`).join('') || '<tr><td colspan="8" class="muted">该履约日还没有订单</td></tr>';
    } catch (e) {
        tb.innerHTML = `<tr><td colspan="8" class="muted">加载失败：${e.message}</td></tr>`;
    }
}

async function showOrderDetail(orderNo) {
    const box = $('#order-detail');
    box.hidden = false;
    box.innerHTML = '<p class="muted">加载中…</p>';
    try {
        const d = await api('/api/admin/orders/' + orderNo);
        const items = d.items.map(i => `
            <tr>
                <td>${i.skuName}${i.substituteName ? `<br><span class="muted">→ 已替换为 ${i.substituteName}</span>` : ''}</td>
                <td>${i.quantity}</td>
                <td>${yuan(i.unitPriceCent)}</td>
                <td>${yuan(i.itemAmountCent)}</td>
                <td>${i.statusCn || i.status}</td>
                <td>${i.estWeightG || 0} / ${i.actualWeightG || '-'}</td>
                <td>${i.refundCent ? yuan(i.refundCent) : '-'}</td>
            </tr>`).join('');
        const logs = d.logs.map(l => `
            <tr>
                <td>${l.fromStatus} → ${l.toStatus}</td>
                <td>${l.operator || ''}</td>
                <td>${l.remark || ''}</td>
                <td>${(l.createdAt || '').replace('T', ' ')}</td>
            </tr>`).join('');
        box.innerHTML = `
            <h3>订单 ${d.orderNo}　<span class="status ${d.status}">${d.statusCn}</span></h3>
            <p class="muted">
                履约日 ${d.salesDate}　实付 ${yuan(d.payAmountCent)} 元　已退 ${yuan(d.refundAmountCent)} 元<br>
                购买人：${d.userNickname || ''}　${d.userPhone || ''}<br>
                自提点：${d.pointName}　${d.pointAddress}
            </p>
            <table>
                <thead><tr><th>商品</th><th>数量</th><th>单价(元)</th><th>小计(元)</th><th>行状态</th><th>标称/实称(g)</th><th>行退款(元)</th></tr></thead>
                <tbody>${items}</tbody>
            </table>
            <h4>状态流转</h4>
            <table>
                <thead><tr><th>变化</th><th>操作人</th><th>备注</th><th>时间</th></tr></thead>
                <tbody>${logs || '<tr><td colspan="4" class="muted">暂无记录</td></tr>'}</tbody>
            </table>`;
    } catch (e) {
        box.innerHTML = `<p class="muted">加载失败：${e.message}</p>`;
    }
}

/* ---------- 批次 ---------- */
/* 用本地年月日拼 yyyy-MM-dd：toISOString() 是 UTC，UTC+8 的凌晨 0-8 点会算成前一天 */
function fmtDate(d) {
    const p = (n) => String(n).padStart(2, '0');
    return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate());
}

function defaultDate(days) {
    const d = new Date();
    d.setDate(d.getDate() + days);
    return fmtDate(d);
}

/**
 * 清空某个履约日的全部业务数据（仅测试用）。
 * 要求把日期手打一遍，防止手滑点掉整个演示库。
 */
async function resetDay() {
    const date = ($('#batch-date') || {}).value;
    if (!date) { alert('先在 ③ 页选好履约日'); return; }
    const typed = prompt(
        `这会删掉 ${date} 的全部订单 / 批次 / 采购单 / 到货单 / 分拣任务 / 退款单 / 对账单，\n` +
        `并把库存占用清零（计划量保留）。不可恢复。\n\n确认请输入这个日期：`);
    if (typed !== date) { alert('日期不一致，已取消'); return; }
    try {
        const r = await api('/api/admin/system/reset-day?salesDate=' + date + '&confirm=DELETE', { method: 'POST' });
        const parts = Object.entries(r).filter(([, v]) => v > 0).map(([k, v]) => `${k} ${v}`);
        alert(`已清空 ${date}：` + (parts.length ? parts.join('，') : '本来就没有数据'));
        loadBatches();
    } catch (e) { alert('清空失败：' + e.message); }
}

async function closeBatch() {
    const salesDate = $('#batch-date').value;
    try {
        const r = await api('/api/admin/batches/close?salesDate=' + salesDate, { method: 'POST' });
        $('#close-result').textContent = '✅ ' + (r.message || `订单 ${r.orderCount} 笔，批次 ${r.batchCount} 个`);
        loadBatches();
    } catch (e) {
        $('#close-result').textContent = '截单失败：' + e.message;
    }
}

/** 采购总览：按 SKU 看「需求 / 已采购 / 已收 / 待收 / 缺口」 */
async function loadPurchaseOverview(date) {
    const tb = $('#table-po-overview tbody');
    if (!tb) return;
    try {
        const list = await api('/api/admin/purchase-orders/overview' + (date ? '?salesDate=' + date : ''));
        tb.innerHTML = list.map(r => {
            const cls = r.receivedQty >= r.demandQty ? '' : 'err';
            return `
            <tr>
                <td>${r.skuName}</td>
                <td>${r.demandQty}</td>
                <td>${r.purchasedQty}</td>
                <td>${r.receivedQty}</td>
                <td>${r.pendingQty}</td>
                <td class="${cls}">${r.hint}</td>
            </tr>`;
        }).join('') || '<tr><td colspan="6" class="muted">这一天还没有采购单，先执行截单</td></tr>';
    } catch (e) {
        tb.innerHTML = `<tr><td colspan="6" class="err">加载失败：${e.message}</td></tr>`;
    }
}

/**
 * 从批次跳到「订单总览」，按该自提点 + 履约日过滤。
 * 用来回答"这一批到底截到了哪几单"——批次表里的"订单数"是聚合值，看不出明细。
 */
function gotoBatchOrders(pointId, salesDate) {
    $('#order-date').value = salesDate || $('#batch-date').value;
    const sel = $('#order-point');
    if (sel) sel.value = String(pointId);
    const tab = document.querySelector('.tabs button[data-tab="orders"]');
    if (tab) tab.click();
}

async function loadBatches() {
    const date = $('#batch-date').value;
    let list;
    try {
        list = await api('/api/admin/batches' + (date ? '?salesDate=' + date : ''));
    } catch (e) {
        $('#table-batches tbody').innerHTML = `<tr><td colspan="7" class="err">加载失败：${e.message}</td></tr>`;
        return;
    }
    const tb = $('#table-batches tbody');
    tb.innerHTML = list.map(b => `
        <tr>
            <td>${b.id}</td>
            <td>${b.batchNo}</td>
            <td>${b.pointName || b.pointId}</td>
            <td>${b.orderCount}</td>
            <td>${b.itemQty}</td>
            <td>${b.status}</td>
            <td>
                <button class="ghost" onclick="gotoBatchOrders(${b.pointId}, '${b.salesDate}')" title="看这个批次到底截到了哪些订单（按自提点跳转到订单总览）">本批订单</button>
                <button class="ghost" onclick="generateTasks(${b.id})" title="给这个批次的每个订单行建一条称重任务">生成分拣任务</button>
                <button class="ghost" onclick="replenish(${b.id})" title="截单后又来了新订单，按新增需求再下一轮采购单">补采</button>
                <button class="ghost" onclick="createDelivery(${b.id})" title="批次分拣完成后才能派车">创建配送单</button>
            </td>
        </tr>`).join('') || '<tr><td colspan="7" class="muted">该履约日还没有批次</td></tr>';
}

async function replenish(batchId) {
    try {
        const r = await api('/api/admin/batches/' + batchId + '/replenish', { method: 'POST' });
        alert(r.message || ('已生成 ' + r.poCount + ' 张补采单，' + r.poItemCount + ' 行明细'));
        loadBatches();
        loadPurchaseOrders();
    } catch (e) {
        alert('补采失败：' + e.message);
    }
}

async function generateTasks(batchId) {
    const r = await api('/api/admin/sorting/generate?batchId=' + batchId, { method: 'POST' });
    alert('已生成 ' + r.created + ' 个分拣任务');
}

/* ---------- 到货 ---------- */
let currentInbound = null;

async function loadPurchaseOrders() {
    const date = $('#po-date').value;
    await loadPurchaseOverview(date);
    let list;
    try {
        list = await api('/api/admin/purchase-orders' + (date ? '?salesDate=' + date : ''));
    } catch (e) {
        $('#table-po tbody').innerHTML =
            `<tr><td colspan="5" class="err">加载失败：${e.message}</td></tr>`;
        return;
    }
    const tb = $('#table-po tbody');
    tb.innerHTML = list.map(po => `
        <tr>
            <td>${po.poNo}</td>
            <td>${po.supplierName}</td>
            <td>${po.totalAmountCent}</td>
            <td>${po.status}</td>
            <td>${po.status === 'RECEIVED'
                ? '<span class="muted">已验收，不用再收</span>'
                : `<button onclick="createInbound(${po.id})">创建到货单</button>`}</td>
        </tr>`).join('') || '<tr><td colspan="5" class="muted">还没有采购单，先执行截单</td></tr>';

    const hint = $('#po-hint');
    const left = list.filter(po => po.status !== 'RECEIVED');
    if (hint) {
        if (list.length && left.length === 0) {
            hint.hidden = false;
            hint.textContent = '这一天的采购单都验收完了。如果之后又来了新订单，回 ③ 截单与批次 再点一次「截单」——'
                + '系统会按新增需求自动补采（原采购单不会被改，因为已经到货了）。';
        } else {
            hint.hidden = true;
        }
    }
}

async function createInbound(poId) {
    try {
        const inb = await api('/api/admin/inbound?poId=' + poId, { method: 'POST' });
        currentInbound = inb;
        $('#receive-box').hidden = false;
        $('#receive-inbound-no').textContent = inb.inboundNo;
        $('#table-receive tbody').innerHTML = inb.items.map(i => `
            <tr>
                <td>${i.skuName}</td>
                <td>${i.expectQty}</td>
                <td><input type="number" min="0" value="${i.expectQty}" data-sku="${i.skuId}" style="width:90px"></td>
            </tr>`).join('');
    } catch (e) {
        alert('创建到货单失败：' + e.message);
    }
}

async function submitReceive() {
    if (!currentInbound) return;
    const items = [...$$('#table-receive input')].map(inp => ({
        skuId: Number(inp.dataset.sku),
        actualQty: Number(inp.value)
    }));
    try {
        const r = await api('/api/admin/inbound/' + currentInbound.id + '/receive', {
            method: 'POST', body: JSON.stringify({ items })
        });
        $('#allocate-result').textContent = [
            r.message ? '⚠ ' + r.message : '',
            `实收 ${r.receivedQty} 件，参与分配订单 ${r.orderCount || 0} 笔，分配 ${r.allocatedQty} 件，缺货 ${r.shortageQty} 件`,
            `退款单 ${r.refundCount} 张，退款 ${yuan(r.refundAmountCent)} 元`,
            r.cancelledOrders.length ? '整单缺货已取消: ' + r.cancelledOrders.join(', ') : '无整单缺货',
            '--- 明细 ---',
            ...r.details.map(d => `${d.skuName}: 实收 ${d.actualQty} / 分配 ${d.allocatedQty} / 缺 ${d.shortageQty}`)
        ].filter(Boolean).join('\n');
    } catch (e) {
        $('#allocate-result').textContent = '录入失败：' + e.message;
    }
}

/* ---------- 分拣称重 ---------- */
async function loadTasks() {
    const list = await api('/api/admin/sorting/tasks?status=PENDING');
    const tb = $('#table-tasks tbody');
    tb.innerHTML = list.map(t => `
        <tr>
            <td>${t.taskNo}</td>
            <td>${t.orderNo}</td>
            <td>${t.skuName}</td>
            <td>${t.estWeightG}${t.planQty > 1 ? `（${t.planQty} 份合计）` : ''}</td>
            <td><input type="number" min="1" value="${t.estWeightG}" data-task="${t.id}" style="width:100px"></td>
            <td><button onclick="submitWeigh(${t.id})">提交称重</button></td>
        </tr>`).join('') || '<tr><td colspan="6" class="muted">没有待称重任务</td></tr>';
}

async function submitWeigh(taskId) {
    const input = document.querySelector(`input[data-task="${taskId}"]`);
    try {
        const r = await api('/api/admin/sorting/tasks/' + taskId + '/weigh', {
            method: 'POST', body: JSON.stringify({ actualWeightG: Number(input.value) })
        });
        $('#weigh-result').textContent =
            `${r.taskNo} ${r.skuName}\n标称 ${r.estWeightG}g → 实称 ${r.actualWeightG}g\n` +
            `差异 ${r.diffG}g (${(r.diffRateBp / 100).toFixed(1)}%)\n动作: ${r.action}  退款: ${r.refundCent} 分\n${r.message}` +
            (r.refundNo ? `\n退款单: ${r.refundNo}` : '');
        loadTasks();
    } catch (e) {
        $('#weigh-result').textContent = '称重失败：' + e.message;
    }
}

/* ---------- 事件绑定 ---------- */
$('#btn-login').onclick = login;
$('#btn-logout').onclick = logout;
$('#btn-refresh-orders').onclick = loadOrders;
$('#btn-close-batch').onclick = closeBatch;
$('#btn-refresh-batches').onclick = loadBatches;
$('#btn-reset-day').onclick = resetDay;
$('#btn-refresh-po').onclick = loadPurchaseOrders;
$('#btn-submit-receive').onclick = submitReceive;
$('#btn-refresh-tasks').onclick = loadTasks;

$$('.tabs button').forEach(btn => {
    btn.onclick = () => {
        $$('.tabs button').forEach(b => b.classList.remove('active'));
        btn.classList.add('active');
        $$('.panel').forEach(p => p.hidden = true);
        $(`[data-panel="${btn.dataset.tab}"]`).hidden = false;
        if (btn.dataset.tab === 'batches' && !$('#batch-date').value) $('#batch-date').value = defaultDate(1);
        if (btn.dataset.tab === 'inbound' && !$('#po-date').value) $('#po-date').value = defaultDate(1);
        if (btn.dataset.tab === 'batches') loadBatches();
        if (btn.dataset.tab === 'inbound') loadPurchaseOrders();
        if (btn.dataset.tab === 'sorting') loadTasks();
        if (btn.dataset.tab === 'inbound') loadSubstitutes();
        if (btn.dataset.tab === 'base') { loadUsers(); loadPointsAdmin(); }
        if (btn.dataset.tab === 'orders') {
            if (!$('#order-date').value) $('#order-date').value = defaultDate(1);
            loadOrders();
        }
        if (btn.dataset.tab === 'stock') {
            if (!$('#stock-date').value) $('#stock-date').value = defaultDate(1);
            loadPlans();
        }
        if (btn.dataset.tab === 'delivery') loadDeliveries();
        if (btn.dataset.tab === 'settlement') loadSettlements();
        if (btn.dataset.tab === 'aftersale') loadAfterSales();
    };
});


/* ---------- 配送与自提 ---------- */
async function loadDeliveries() {
    const list = await api('/api/admin/deliveries');
    const tb = $('#table-delivery tbody');
    tb.innerHTML = list.map(d => `
        <tr>
            <td>${d.deliveryNo}</td>
            <td>${d.pointName || d.pointId}</td>
            <td>${d.driverName || '-'}</td>
            <td>${d.status}</td>
            <td>${actions(d)}</td>
        </tr>`).join('') || '<tr><td colspan="5" class="muted">还没有配送单</td></tr>';
}

function actions(d) {
    if (d.status === 'PENDING') {
        return `<button onclick="assignDelivery(${d.id})">派单</button>
                <button class="ghost" onclick="markException(${d.id})">标记异常</button>`;
    }
    if (d.status === 'ASSIGNED') {
        return `<button onclick="departDelivery(${d.id})">发车</button>
                <button class="ghost" onclick="markException(${d.id})">标记异常</button>`;
    }
    if (d.status === 'IN_TRANSIT') {
        return `<button onclick="arriveDelivery(${d.id})">到达</button>
                <button class="ghost" onclick="markException(${d.id})">标记异常</button>`;
    }
    if (d.status === 'EXCEPTION') {
        return `<button onclick="reassignDelivery(${d.id})">改派</button>`;
    }
    return '<span class="muted">-</span>';
}

/** 常见配送异常原因，直接给运营选，省得每次手打 */
const EXCEPTION_REASONS = '车辆故障 / 交通管制 / 雨雪封路 / 司机请假 / 超载需分车 / 找不到自提点';

/**
 * 标记异常：这趟送不到，但**货没丢没坏**，还在车上或点位上。
 * 订单状态不变（在途仍是配送中、没发车仍是已分拣），所以之后可以改派。
 */
async function markException(id) {
    const reason = prompt('异常原因（常见：' + EXCEPTION_REASONS + '）', '车辆故障');
    if (!reason) return;
    try {
        await api('/api/admin/deliveries/' + id + '/exception?remark=' + encodeURIComponent(reason), { method: 'POST' });
        alert('已标记异常：' + reason + '\n货还在车上/点位上，可以点「改派」换个师傅继续送。');
        loadDeliveries();
    } catch (e) { alert('标记失败：' + e.message); }
}

/** 改派：换师傅/车继续送，订单状态不变，不需要回滚库存或资金 */
async function reassignDelivery(id) {
    const name = prompt('新司机姓名', '李师傅');
    if (!name) return;
    const phone = prompt('新司机电话', '13933334444');
    if (!phone) return;
    const reason = prompt('改派原因（可留空）', '车辆故障');
    try {
        const url = '/api/admin/deliveries/' + id + '/reassign'
            + (reason ? '?reason=' + encodeURIComponent(reason) : '');
        await api(url, { method: 'POST', body: JSON.stringify({ driverName: name, driverPhone: phone }) });
        alert('已改派给 ' + name + '，状态回到「已派单」，重新发车即可。');
        loadDeliveries();
    } catch (e) { alert('改派失败：' + e.message); }
}

async function createDelivery(batchId) {
    try {
        const d = await api('/api/admin/deliveries?batchId=' + batchId, { method: 'POST' });
        alert('已创建配送单 ' + d.deliveryNo + '，去「配送与自提」页签派单');
        loadDeliveries();
    } catch (e) { alert('创建失败：' + e.message); }
}

async function assignDelivery(id) {
    const name = prompt('司机姓名', '王师傅');
    if (!name) return;
    const phone = prompt('司机电话', '13911112222');
    if (!phone) return;
    await api('/api/admin/deliveries/' + id + '/assign', {
        method: 'POST', body: JSON.stringify({ driverName: name, driverPhone: phone })
    });
    loadDeliveries();
}

async function departDelivery(id) {
    await api('/api/admin/deliveries/' + id + '/depart', { method: 'POST' });
    loadDeliveries();
}

async function arriveDelivery(id) {
    await api('/api/admin/deliveries/' + id + '/arrive', { method: 'POST' });
    loadDeliveries();
}

async function verifyPickup() {
    const orderNo = $('#pickup-order').value.trim();
    const code = $('#pickup-code').value.trim();
    try {
        await api('/api/admin/pickup/verify', {
            method: 'POST', body: JSON.stringify({ orderNo, code })
        });
        $('#pickup-msg').textContent = '核销成功：' + orderNo;
        loadDeliveries();
    } catch (e) {
        $('#pickup-msg').textContent = '核销失败：' + e.message;
    }
}

$('#btn-load-delivery').onclick = loadDeliveries;
$('#btn-refresh-delivery').onclick = loadDeliveries;
$('#btn-verify-pickup').onclick = verifyPickup;

/* ---------- 对账 ---------- */
async function generateSettlement() {
    const date = $('#settle-date').value;
    try {
        const r = await api('/api/admin/settlements/generate' + (date ? '?salesDate=' + date : ''), { method: 'POST' });
        alert('已生成 ' + r.points + ' 个自提点的对账单');
        loadSettlements();
    } catch (e) { alert('生成失败：' + e.message); }
}

async function loadSettlements() {
    const date = $('#settle-date').value;
    const list = await api('/api/admin/settlements' + (date ? '?salesDate=' + date : ''));
    const tb = $('#table-settle tbody');
    tb.innerHTML = list.map(s => `
        <tr>
            <td>${s.settlementNo}</td>
            <td>${s.pointName || s.pointId}</td>
            <td>${s.orderAmountCent}</td>
            <td>${s.paidAmountCent}</td>
            <td>${s.refundAmountCent}</td>
            <td>${s.diffCent}</td>
            <td>${s.status}</td>
            <td><button class="ghost" onclick="settleDetail(${s.id})">明细</button></td>
        </tr>`).join('') || '<tr><td colspan="8" class="muted">还没有对账单，点「生成对账」</td></tr>';
}

async function settleDetail(id) {
    const s = await api('/api/admin/settlements/' + id);
    const box = $('#settle-detail');
    box.hidden = false;
    box.textContent = `${s.settlementNo}  ${s.status}\n` +
        `应收 ${s.orderAmountCent} / 实收 ${s.paidAmountCent} / 应退 ${s.refundAmountCent} / 差额 ${s.diffCent}\n` +
        '--- 明细 ---\n' +
        s.items.map(i => `${i.orderNo} 应收${i.orderAmountCent} 实收${i.paidAmountCent} 退${i.refundAmountCent} 差${i.diffCent} [${i.diffType}]`).join('\n');
}

$('#btn-gen-settle').onclick = generateSettlement;
$('#btn-refresh-settle').onclick = loadSettlements;
$('#btn-refresh-as').onclick = loadAfterSales;
$('#as-status').onchange = loadAfterSales;

/* ---------- 售后 ---------- */
const AS_STATUS_CN = { INIT: '待审核', PROCESSING: '已通过', REJECTED: '已驳回' };
const AS_TYPE_CN = { QUALITY: '质量问题', REFUND: '仅退款', SUBSTITUTE: '想换货' };

async function loadAfterSales() {
    const tb = $('#table-as tbody');
    const status = ($('#as-status') || {}).value || '';
    try {
        const list = await api('/api/admin/after-sales' + (status ? '?status=' + status : ''));
        tb.innerHTML = list.map(r => `
            <tr>
                <td>${r.asNo}</td>
                <td>${r.orderNo}</td>
                <td>${AS_TYPE_CN[r.asType] || r.asType}</td>
                <td>${r.reason}</td>
                <td>${yuan(r.amountCent)} 元</td>
                <td><span class="badge ${r.status}">${AS_STATUS_CN[r.status] || r.status}</span></td>
                <td>${r.status === 'INIT'
                    ? `<button onclick="auditAfterSale(${r.id}, true)">通过并退款</button>
                       <button class="ghost" onclick="auditAfterSale(${r.id}, false)">驳回</button>`
                    : `<span class="muted">${r.handleRemark || '-'}</span>`}</td>
            </tr>`).join('') || '<tr><td colspan="7" class="muted">没有售后单</td></tr>';
    } catch (e) {
        tb.innerHTML = `<tr><td colspan="7" class="err">加载失败：${e.message}</td></tr>`;
    }
}

async function auditAfterSale(id, approved) {
    const remark = prompt(approved ? '审核备注（可留空）' : '驳回理由（会给用户看）',
        approved ? '审核通过，按申请金额退款' : '照片无法证明质量问题');
    if (remark === null) return;
    try {
        await api(`/api/admin/after-sales/${id}/audit?approved=${approved}&remark=${encodeURIComponent(remark)}`,
            { method: 'POST' });
        alert(approved ? '已通过，退款单已生成（60 秒内自动推进到账）' : '已驳回');
        loadAfterSales();
    } catch (e) { alert('操作失败：' + e.message); }
}

/* ---------- 库存排产 ---------- */
async function loadPlans() {
    if (!$('#stock-date').value) $('#stock-date').value = defaultDate(1);
    const date = $('#stock-date').value;
    $('#plan-msg').textContent = '';
    try {
        const rows = await api('/api/admin/stock/plans?salesDate=' + date);
        $('#table-plans tbody').innerHTML = rows.map(r => `
            <tr>
                <td>${r.skuName}</td>
                <td>${r.estWeightG}</td>
                <td>${yuan(r.priceCent)}</td>
                <td><input type="number" min="0" value="${r.planQty}" data-sku="${r.skuId}" style="width:90px"
                           title="可售上限；不能小于已预占 ${r.reservedQty}"></td>
                <td>${r.demandQty}</td>
                <td>${r.lastSoldQty}</td>
                <td>${r.reservedQty}</td>
                <td class="muted">${r.suggestQty}</td>
            </tr>`).join('') || '<tr><td colspan="8" class="muted">没有商品数据</td></tr>';
    } catch (e) {
        $('#table-plans tbody').innerHTML = `<tr><td colspan="8" class="err">加载失败：${e.message}</td></tr>`;
    }
}

function applySuggest() {
    const inputs = [...$$('#table-plans input')];
    if (!inputs.length) { $('#plan-msg').textContent = '先「加载排产」再操作'; return; }
    inputs.forEach(inp => {
        const row = inp.closest('tr');
        const suggest = Number(row.children[7].textContent) || 0;
        const reserved = Number(row.children[6].textContent) || 0;
        inp.value = Math.max(suggest, reserved);
    });
    $('#plan-msg').textContent = '已填入建议值，确认后点「保存计划量」';
}

async function savePlans() {
    const date = $('#stock-date').value;
    const items = [...$$('#table-plans input')].map(inp => ({
        skuId: Number(inp.dataset.sku),
        planQty: Number(inp.value)
    }));
    if (!items.length) { $('#plan-msg').textContent = '没有可保存的数据'; return; }
    try {
        const r = await api('/api/admin/stock/plans?salesDate=' + date, {
            method: 'PUT', body: JSON.stringify(items)
        });
        $('#plan-msg').textContent = '✅ 已保存 ' + r.saved + ' 个 SKU 的计划量，用户端可售量已同步';
        loadPlans();
    } catch (e) {
        $('#plan-msg').textContent = '保存失败：' + e.message;
    }
}

async function initStockRows() {
    if (!$('#stock-date').value) $('#stock-date').value = defaultDate(1);
    try {
        const r = await api('/api/admin/stock/init?days=3', { method: 'POST' });
        const txt = Object.entries(r).map(([d, n]) => `${d}: 新建 ${n} 行`).join('；');
        $('#plan-msg').textContent = '库存行已补齐 → ' + txt;
        loadPlans();
    } catch (e) {
        $('#plan-msg').textContent = '补齐失败：' + e.message;
    }
}

$('#btn-load-plans').onclick = loadPlans;
$('#btn-apply-suggest').onclick = applySuggest;
$('#btn-save-plans').onclick = savePlans;
$('#btn-init-stock').onclick = initStockRows;

/* ---------- 使用手册 ---------- */
$('#btn-manual').onclick = () => { $('#manual-modal').hidden = false; };
$('#btn-close-manual').onclick = () => { $('#manual-modal').hidden = true; };
$('#manual-modal').onclick = (e) => { if (e.target.id === 'manual-modal') $('#manual-modal').hidden = true; };

/* ---------- 补采 / 重新分配 按钮 ---------- */
if ($('#btn-reallocate')) {
    $('#btn-reallocate').onclick = () => {
        if (!currentInbound) { $('#allocate-result').textContent = '先创建或选择一张到货单'; return; }
        api('/api/admin/inbound/' + currentInbound.id + '/reallocate', { method: 'POST' })
            .then(r => { $('#allocate-result').textContent = (r.message || '') + '\n实收 ' + r.receivedQty + ' 件，分配 ' + r.allocatedQty + '，缺货 ' + r.shortageQty; })
            .catch(e => { $('#allocate-result').textContent = '重新分配失败：' + e.message; });
    };
}

/* ---------- 缺货替换 ---------- */
async function loadSubstitutes() {
    const tb = $('#table-substitutes tbody');
    try {
        const list = await api('/api/admin/substitutes');
        tb.innerHTML = list.map(r => {
            const opts = r.candidates.length
                ? r.candidates.map(c => `<option value="${c.skuId}" data-avail="${c.availableQty}">${c.skuName} · ${yuan(c.priceCent)}元 · 可售${c.availableQty}</option>`).join('')
                : '<option value="">无可用替代品</option>';
            const first = r.candidates[0];
            const maxQty = first ? Math.max(1, Math.min(first.availableQty, r.quantity)) : r.quantity;
            return `
            <tr>
                <td>${r.orderNo}</td>
                <td>${r.skuName}</td>
                <td>${r.quantity}</td>
                <td>${yuan(r.unitPriceCent)}</td>
                <td><select id="sub-${r.itemId}" data-need="${r.quantity}" onchange="syncSubQty(${r.itemId})"
                        ${r.candidates.length ? '' : 'disabled'}>${opts}</select></td>
                <td><input type="number" id="qty-${r.itemId}" min="1" max="${maxQty}" value="${maxQty}"
                        style="width:70px" ${r.candidates.length ? '' : 'disabled'}></td>
                <td>
                    <button class="ghost" ${r.candidates.length ? '' : 'disabled'}
                            onclick="confirmSubstitute(${r.itemId})">确认替换</button>
                    <button class="ghost" onclick="giveUpSubstitute(${r.itemId})">放弃并退款</button>
                </td>
            </tr>`;
        }).join('') || '<tr><td colspan="7" class="muted">没有待处理的替换</td></tr>';
    } catch (e) {
        tb.innerHTML = `<tr><td colspan="7" class="err">加载失败：${e.message}</td></tr>`;
    }
}

/** 换了个替代品，把「换几件」的上限和默认值跟着改 */
function syncSubQty(itemId) {
    const sel = $('#sub-' + itemId);
    const inp = $('#qty-' + itemId);
    if (!sel || !inp) return;
    const opt = sel.selectedOptions && sel.selectedOptions[0];
    const avail = Number((opt && opt.dataset.avail) || 0);
    const need = Number(sel.dataset.need || 0);
    const max = Math.max(1, Math.min(avail, need));
    inp.max = max;
    inp.value = max;
}

async function confirmSubstitute(itemId) {
    const sel = $('#sub-' + itemId);
    if (!sel || !sel.value) { alert('没有可选替代品'); return; }
    const qty = Number(($('#qty-' + itemId) || {}).value || 0);
    try {
        const url = '/api/admin/substitutes/' + itemId + '/confirm?substituteSkuId=' + sel.value
            + (qty > 0 ? '&qty=' + qty : '');
        const r = await api(url, { method: 'POST' });
        let msg = '已替换 ' + r.substituteQty + ' 件为 ' + r.substituteName;
        if (r.diffRefundCent > 0) msg += `，差价 ${yuan(r.diffRefundCent)} 元已生成退款单`;
        if (r.remainderQty > 0) msg += `；剩下 ${r.remainderQty} 件换不了，已按原价退款 ${yuan(r.remainderRefundCent)} 元`;
        alert(msg);
        loadSubstitutes();
    } catch (e) { alert('替换失败：' + e.message); }
}

async function giveUpSubstitute(itemId) {
    if (!confirm('确定放弃替换？该行会按缺货全额退款。')) return;
    try {
        const r = await api('/api/admin/substitutes/' + itemId + '/give-up', { method: 'POST' });
        alert(`已放弃替换，退款 ${yuan(r.refundCent)} 元`);
        loadSubstitutes();
    } catch (e) { alert('操作失败：' + e.message); }
}

$('#btn-load-substitutes').onclick = loadSubstitutes;

/* ---------- 退款批量执行 / 对账导出 ---------- */
async function executePendingRefunds() {
    try {
        const r = await api('/api/admin/refunds/execute-pending?limit=100', { method: 'POST' });
        alert(`处理 ${r.processed} 笔：成功 ${r.success}，失败 ${r.failed}`);
        loadSettlements();
    } catch (e) { alert('执行失败：' + e.message); }
}

async function exportSettlementCsv() {
    const date = $('#settle-date').value;
    try {
        const res = await fetch('/api/admin/settlements/export' + (date ? '?salesDate=' + date : ''), {
            headers: { Authorization: 'Bearer ' + state.token }
        });
        if (!res.ok) throw new Error('HTTP ' + res.status);
        const blob = await res.blob();
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = 'settlement-' + (date || 'latest') + '.csv';
        document.body.appendChild(a);
        a.click();
        a.remove();
        URL.revokeObjectURL(url);
    } catch (e) {
        alert('导出失败：' + e.message);
    }
}

$('#btn-execute-refunds').onclick = executePendingRefunds;
$('#btn-export-settle').onclick = exportSettlementCsv;

/* ---------- 基础数据：用户 / 自提点 ---------- */
async function loadUsers() {
    const tb = $('#table-users tbody');
    try {
        const list = await api('/api/admin/users');
        tb.innerHTML = list.map(u => `
            <tr>
                <td>${u.id}</td>
                <td>${u.phone}</td>
                <td>${u.nickname}</td>
                <td>${u.status === 1 ? '启用' : '<b>停用</b>'}</td>
                <td>${(u.createdAt || '').replace('T', ' ')}</td>
                <td><button class="ghost" onclick="toggleUser(${u.id}, ${u.status === 1 ? 0 : 1})">
                    ${u.status === 1 ? '停用' : '启用'}</button></td>
            </tr>`).join('') || '<tr><td colspan="6" class="muted">还没有用户</td></tr>';
    } catch (e) {
        tb.innerHTML = `<tr><td colspan="6" class="err">加载失败：${e.message}</td></tr>`;
    }
}

async function createUser() {
    const phone = $('#new-user-phone').value.trim();
    const nickname = $('#new-user-nick').value.trim();
    if (!phone) { $('#base-msg').textContent = '请填手机号'; return; }
    try {
        const u = await api('/api/admin/users?phone=' + encodeURIComponent(phone)
            + '&nickname=' + encodeURIComponent(nickname), { method: 'POST' });
        $('#base-msg').textContent = `已新增 ${u.nickname}（${u.phone}），默认密码 123456`;
        $('#new-user-phone').value = '';
        $('#new-user-nick').value = '';
        loadUsers();
    } catch (e) { $('#base-msg').textContent = '新增失败：' + e.message; }
}

async function toggleUser(id, status) {
    try {
        await api(`/api/admin/users/${id}/status?status=${status}`, { method: 'PUT' });
        loadUsers();
    } catch (e) { $('#base-msg').textContent = '操作失败：' + e.message; }
}

async function loadPointsAdmin() {
    const tb = $('#table-points tbody');
    try {
        const list = await api('/api/admin/points');
        tb.innerHTML = list.map(p => `
            <tr>
                <td>${p.id}</td>
                <td>${p.name}</td>
                <td>${p.community || ''}</td>
                <td>${p.address || ''}</td>
                <td>${p.leaderName || ''}<br><span class="muted">${p.leaderPhone || ''}</span></td>
                <td>${(p.openTime || '').slice(0, 5)} ~ ${(p.closeTime || '').slice(0, 5)}</td>
                <td>${p.status === 1 ? '启用' : '<b>停用</b>'}</td>
                <td><button class="ghost" onclick="togglePoint(${p.id}, ${p.status === 1 ? 0 : 1})">
                    ${p.status === 1 ? '停用' : '启用'}</button></td>
            </tr>`).join('') || '<tr><td colspan="8" class="muted">还没有自提点</td></tr>';
    } catch (e) {
        tb.innerHTML = `<tr><td colspan="8" class="err">加载失败：${e.message}</td></tr>`;
    }
}

async function createPoint() {
    const q = new URLSearchParams({
        name: $('#new-point-name').value.trim(),
        community: $('#new-point-community').value.trim(),
        address: $('#new-point-address').value.trim(),
        leaderName: $('#new-point-leader').value.trim(),
        leaderPhone: $('#new-point-phone').value.trim(),
        openTime: $('#new-point-open').value.trim(),
        closeTime: $('#new-point-close').value.trim()
    });
    if (!q.get('name')) { $('#base-msg').textContent = '请填自提点名称'; return; }
    try {
        const p = await api('/api/admin/points?' + q.toString(), { method: 'POST' });
        $('#base-msg').textContent = `已新增自提点 ${p.name}`;
        loadPointsAdmin();
    } catch (e) { $('#base-msg').textContent = '新增失败：' + e.message; }
}

async function togglePoint(id, status) {
    try {
        await api(`/api/admin/points/${id}/status?status=${status}`, { method: 'PUT' });
        loadPointsAdmin();
    } catch (e) { $('#base-msg').textContent = '操作失败：' + e.message; }
}

$('#btn-refresh-users').onclick = loadUsers;
$('#btn-create-user').onclick = createUser;
$('#btn-refresh-points').onclick = loadPointsAdmin;
$('#btn-create-point').onclick = createPoint;

/* 已登录则直接进入 */
if (state.token) {
    $('#login-panel').hidden = true;
    $('#app').hidden = false;
    $('#btn-logout').hidden = false;
    $('#batch-date').value = defaultDate(1);
    $('#po-date').value = defaultDate(1);
    loadOrders().catch(() => logout());
}
