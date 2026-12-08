export function renderAdminHtml() {
  return `<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>学伴云端答题网关 · 管理后台</title>
  <style>
    :root {
      --bg: #f4f6fb;
      --card: #ffffff;
      --text: #0f172a;
      --muted: #64748b;
      --line: #e2e8f0;
      --primary: #007aff;
      --danger: #ef4444;
      --ok: #16a34a;
      --warn: #f59e0b;
    }
    @media (prefers-color-scheme: dark) {
      :root {
        --bg: #0b1120;
        --card: #111827;
        --text: #f1f5f9;
        --muted: #94a3b8;
        --line: #1f2937;
        --primary: #3b82f6;
      }
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "PingFang SC", "Microsoft YaHei", sans-serif;
      background: var(--bg);
      color: var(--text);
      line-height: 1.5;
    }
    .container { max-width: 1120px; margin: 0 auto; padding: 20px 16px 48px; }
    .card {
      background: var(--card);
      border: 1px solid var(--line);
      border-radius: 14px;
      padding: 18px;
      margin-bottom: 16px;
    }
    .row { display: flex; gap: 12px; flex-wrap: wrap; align-items: center; }
    .between { justify-content: space-between; }
    h1 { font-size: 20px; margin: 0; }
    h2 { font-size: 16px; margin: 0 0 12px; }
    input, select {
      padding: 8px 10px;
      border: 1px solid var(--line);
      border-radius: 8px;
      background: transparent;
      color: var(--text);
      font-size: 14px;
    }
    button {
      padding: 8px 14px;
      border-radius: 8px;
      border: none;
      background: var(--primary);
      color: #fff;
      font-size: 13px;
      font-weight: 600;
      cursor: pointer;
    }
    button.secondary { background: transparent; color: var(--text); border: 1px solid var(--line); }
    button.danger { background: var(--danger); }
    button.small { padding: 5px 10px; font-size: 12px; }
    table { width: 100%; border-collapse: collapse; font-size: 13px; }
    th, td { text-align: left; padding: 10px 8px; border-bottom: 1px solid var(--line); vertical-align: middle; }
    th { color: var(--muted); font-weight: 600; }
    .badge {
      display: inline-block;
      padding: 2px 8px;
      border-radius: 999px;
      font-size: 11px;
      font-weight: 600;
    }
    .badge.ok { background: rgba(22,163,74,.14); color: var(--ok); }
    .badge.warn { background: rgba(245,158,11,.15); color: var(--warn); }
    .badge.danger { background: rgba(239,68,68,.15); color: var(--danger); }
    .muted { color: var(--muted); font-size: 12px; }
    .hidden { display: none; }
    .stat-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 12px; margin-bottom: 16px; }
    .stat-box { background: var(--card); border: 1px solid var(--line); border-radius: 12px; padding: 14px; }
    .stat-val { font-size: 22px; font-weight: 700; margin-top: 4px; }
    .table-wrap { overflow-x: auto; }
  </style>
</head>
<body>
  <div class="container">
    <div id="loginBox" class="card" style="max-width:400px;margin:60px auto;">
      <h2>学伴云端网关 · 管理员登录</h2>
      <p class="muted">使用服务器 .env 中配置的 ADMIN_PASSWORD 登录</p>
      <div class="row" style="margin-top:12px;">
        <input id="adminPassword" type="password" placeholder="管理员密码" style="flex:1;" />
        <button onclick="login()">登录</button>
      </div>
      <p id="loginErr" class="muted" style="color:var(--danger);margin-top:8px;"></p>
    </div>

    <div id="appBox" class="hidden">
      <div class="card row between">
        <div>
          <h1>学伴云端答题网关</h1>
          <div class="muted">后付费白名单 · 设备绑定 · 用量计费管理</div>
        </div>
        <div class="row">
          <input id="monthPicker" type="month" onchange="loadOverview()" />
          <button class="secondary" onclick="exportCsv()">导出月度 CSV</button>
          <button class="secondary" onclick="loadOverview()">刷新</button>
          <button class="danger" onclick="logout()">退出</button>
        </div>
      </div>

      <div class="stat-grid">
        <div class="stat-box"><div class="muted">授权账号数</div><div class="stat-val" id="statAccounts">0</div></div>
        <div class="stat-box"><div class="muted">本月请求次数</div><div class="stat-val" id="statRequests">0</div></div>
        <div class="stat-box"><div class="muted">本月总 Token（含识图）</div><div class="stat-val" id="statTokens">0</div></div>
        <div class="stat-box"><div class="muted">本月搜索调用</div><div class="stat-val" id="statSearches">0</div></div>
        <div class="stat-box"><div class="muted">本月预估总费用</div><div class="stat-val" id="statCost">¥0.000</div></div>
        <div class="stat-box"><div class="muted">DeepSeek 实时余额</div><div class="stat-val" id="statBalance">-</div><div class="muted" id="statPeakBadge">-</div></div>
      </div>

      <div class="card">
        <h2>使用申请审批（通过后自动将姓名设为备注）</h2>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>申请时间</th>
                <th>PUID / 姓名</th>
                <th>设备型号</th>
                <th>状态</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody id="applicationsTbody"></tbody>
          </table>
        </div>
      </div>

      <div class="card">
        <h2>新增 / 更新后付费白名单账号</h2>
        <div class="row">
          <input id="fPuid" placeholder="学习通 PUID (必填)" style="width:150px;" />
          <input id="fRemark" placeholder="姓名/备注" style="width:140px;" />
          <input id="fLimitYuan" type="number" step="1" value="20" placeholder="月上限(元)" style="width:110px;" />
          <input id="fMaxDevices" type="number" min="1" value="1" placeholder="设备上限" style="width:90px;" />
          <select id="fStatus">
            <option value="ACTIVE">启用</option>
            <option value="SUSPENDED">停用</option>
          </select>
          <button onclick="saveAccount()">保存账号</button>
        </div>
      </div>

      <div class="card">
        <h2>白名单账号与本月用量</h2>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>PUID / 备注</th>
                <th>状态</th>
                <th>设备绑定</th>
                <th>本月 Token（含图）</th>
                <th>搜索次数</th>
                <th>预估费用 / 上限</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody id="accountsTbody"></tbody>
          </table>
        </div>
      </div>

      <div class="card">
        <div class="row between" style="margin-bottom:10px;">
          <div>
            <h2 style="margin:0;">模型与计费单价配置（高峰基价 + 闲时折扣）</h2>
            <div class="muted">北京时间工作日 9:00-12:00、14:00-18:00 为高峰，其余时段自动按闲时折扣计费</div>
          </div>
          <button class="secondary" onclick="syncOfficialPricing()">拉取 DeepSeek 官方价格</button>
        </div>
        <div class="row">
          <label class="muted">模型 <input id="sModel" style="width:160px;margin-left:4px;" /></label>
          <label class="muted">命中输入(元/M) <input id="sInputHitYuan" type="number" step="0.01" style="width:90px;margin-left:4px;" /></label>
          <label class="muted">未命中输入(元/M) <input id="sInputYuan" type="number" step="0.01" style="width:90px;margin-left:4px;" /></label>
          <label class="muted">输出(元/M) <input id="sOutputYuan" type="number" step="0.01" style="width:90px;margin-left:4px;" /></label>
          <label class="muted">闲时折扣(%) <input id="sOffpeakPct" type="number" min="10" max="100" style="width:76px;margin-left:4px;" /></label>
          <label class="muted">搜索(元/次) <input id="sSearchYuan" type="number" step="0.001" style="width:90px;margin-left:4px;" /></label>
          <button onclick="saveSettings()">保存配置</button>
        </div>
      </div>

      <div class="card">
        <h2>本月最近调用流水</h2>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>时间</th>
                <th>PUID</th>
                <th>模型</th>
                <th>输入 / 输出 Token</th>
                <th>图片数</th>
                <th>搜索次数</th>
                <th>预估花费</th>
              </tr>
            </thead>
            <tbody id="ledgerTbody"></tbody>
          </table>
        </div>
      </div>
    </div>
  </div>

  <script>
    const basePrefix = location.pathname.replace(/\\/admin\\/?$/, '');
    const api = (p) => basePrefix + p;
    const fmtYuan = (li) => '¥' + (Number(li || 0) / 1000).toFixed(3);
    const fmtTime = (ts) => new Date(Number(ts)).toLocaleString('zh-CN');

    function initMonth() {
      const now = new Date(Date.now() + 8 * 3600 * 1000);
      document.getElementById('monthPicker').value = now.toISOString().slice(0, 7);
    }

    async function login() {
      const password = document.getElementById('adminPassword').value;
      const err = document.getElementById('loginErr');
      err.textContent = '';
      const resp = await fetch(api('/admin/api/login'), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ password })
      });
      if (!resp.ok) {
        const d = await resp.json().catch(() => ({}));
        err.textContent = d.message || '登录失败';
        return;
      }
      document.getElementById('loginBox').classList.add('hidden');
      document.getElementById('appBox').classList.remove('hidden');
      await loadOverview();
    }

    async function logout() {
      await fetch(api('/admin/api/logout'), { method: 'POST' });
      location.reload();
    }

    async function loadOverview() {
      const month = document.getElementById('monthPicker').value;
      const resp = await fetch(api('/admin/api/overview?month=' + encodeURIComponent(month)));
      if (resp.status === 401) {
        document.getElementById('loginBox').classList.remove('hidden');
        document.getElementById('appBox').classList.add('hidden');
        return;
      }
      document.getElementById('loginBox').classList.add('hidden');
      document.getElementById('appBox').classList.remove('hidden');
      const data = await resp.json();

      const accounts = data.accounts || [];
      let totalReq = 0, totalTok = 0, totalSearch = 0, totalCost = 0;
      const tbody = document.getElementById('accountsTbody');
      tbody.innerHTML = '';

      for (const a of accounts) {
        totalReq += a.requestCount;
        totalTok += a.totalTokens;
        totalSearch += a.searchCount;
        totalCost += a.costLi;

        const bindCount = (a.bindings || []).length;
        const bindText = bindCount > 0
          ? '<span class="badge ok">已绑 ' + bindCount + '/' + a.maxDevices + '</span><div class="muted">' +
            a.bindings.map(b => (b.device_model || '未知设备') + ' (' + b.device_id.slice(0, 8) + ')').join(', ') + '</div>'
          : '<span class="badge warn">待首次绑定</span>';

        const statusBadge = a.status === 'ACTIVE'
          ? '<span class="badge ok">启用</span>'
          : '<span class="badge danger">停用</span>';

        const tr = document.createElement('tr');
        tr.innerHTML =
          '<td><strong>' + a.puid + '</strong><div class="muted">' + (a.remark || '-') + '</div></td>' +
          '<td>' + statusBadge + '</td>' +
          '<td>' + bindText + '</td>' +
          '<td>' + a.totalTokens.toLocaleString() + '<div class="muted">图 ' + a.imageCount + ' 张 · ' + a.requestCount + ' 次</div></td>' +
          '<td>' + a.searchCount + '</td>' +
          '<td><strong>' + fmtYuan(a.costLi) + '</strong> / ' + fmtYuan(a.creditLimitLi) + '</td>' +
          '<td class="row">' +
            '<button class="secondary small" onclick="fillAccount(\\'' + a.puid + '\\',\\'' + (a.remark || '').replace(/'/g, '') + '\\',' + (a.creditLimitLi / 1000) + ',' + a.maxDevices + ',\\'' + a.status + '\\')">编辑</button>' +
            '<button class="secondary small" onclick="resetDevice(\\'' + a.puid + '\\')">重置设备</button>' +
            '<button class="danger small" onclick="deleteAccount(\\'' + a.puid + '\\')">删除</button>' +
          '</td>';
        tbody.appendChild(tr);
      }

      document.getElementById('statAccounts').textContent = accounts.length;
      document.getElementById('statRequests').textContent = totalReq;
      document.getElementById('statTokens').textContent = totalTok.toLocaleString();
      document.getElementById('statSearches').textContent = totalSearch;
      document.getElementById('statCost').textContent = fmtYuan(totalCost);

      const appBody = document.getElementById('applicationsTbody');
      appBody.innerHTML = '';
      const apps = data.applications || [];
      if (apps.length === 0) {
        appBody.innerHTML = '<tr><td colspan="5" class="muted">暂无申请记录</td></tr>';
      } else {
        for (const ap of apps) {
          const stBadge = ap.status === 'PENDING'
            ? '<span class="badge warn">待审批</span>'
            : (ap.status === 'APPROVED' ? '<span class="badge ok">已通过</span>' : '<span class="badge danger">已拒绝</span>');
          const tr = document.createElement('tr');
          tr.innerHTML =
            '<td>' + fmtTime(ap.created_at) + '</td>' +
            '<td><strong>' + ap.puid + '</strong><div class="muted">' + (ap.name || '-') + '</div></td>' +
            '<td>' + (ap.device_model || '-') + '<div class="muted">' + (ap.device_id || '').slice(0, 10) + '</div></td>' +
            '<td>' + stBadge + '</td>' +
            '<td class="row">' +
              (ap.status === 'PENDING'
                ? '<button class="small" onclick="approveApp(' + ap.id + ')">允许开通</button><button class="danger small" onclick="rejectApp(' + ap.id + ')">拒绝</button>'
                : '<span class="muted">已处理</span>') +
            '</td>';
          appBody.appendChild(tr);
        }
      }

      const s = data.settings;
      document.getElementById('sModel').value = s.deepseekModel;
      document.getElementById('sInputHitYuan').value = ((s.inputHitPricePer1mLi || 40) / 1000).toFixed(2);
      document.getElementById('sInputYuan').value = (s.inputPricePer1mLi / 1000).toFixed(2);
      document.getElementById('sOutputYuan').value = (s.outputPricePer1mLi / 1000).toFixed(2);
      document.getElementById('sOffpeakPct').value = s.offpeakDiscountPercent || 50;
      document.getElementById('sSearchYuan').value = (s.searchPricePerCallLi / 1000).toFixed(3);
      document.getElementById('statPeakBadge').textContent = s.isPeakNow
        ? '当前高峰时段 (100%)'
        : '当前闲时时段 (' + (s.offpeakDiscountPercent || 50) + '%)';

      fetch(api('/admin/api/deepseek-balance')).then(r => r.json()).then(b => {
        if (b && b.ok && b.balance) {
          document.getElementById('statBalance').textContent = '¥' + b.balance.totalBalance;
        }
      }).catch(() => {});

      const ledgerBody = document.getElementById('ledgerTbody');
      ledgerBody.innerHTML = '';
      for (const l of (data.ledger || [])) {
        const tr = document.createElement('tr');
        tr.innerHTML =
          '<td>' + fmtTime(l.created_at) + '</td>' +
          '<td>' + l.puid + '</td>' +
          '<td>' + l.model + '</td>' +
          '<td>' + l.prompt_tokens + ' / ' + l.completion_tokens + '</td>' +
          '<td>' + l.image_count + '</td>' +
          '<td>' + l.search_count + '</td>' +
          '<td>' + fmtYuan(l.cost_li) + '</td>';
        ledgerBody.appendChild(tr);
      }
    }

    function fillAccount(puid, remark, limitYuan, maxDevices, status) {
      document.getElementById('fPuid').value = puid;
      document.getElementById('fRemark').value = remark;
      document.getElementById('fLimitYuan').value = limitYuan;
      document.getElementById('fMaxDevices').value = maxDevices;
      document.getElementById('fStatus').value = status;
    }

    async function saveAccount() {
      const puid = document.getElementById('fPuid').value.trim();
      if (!puid) return alert('请填写 PUID');
      await fetch(api('/admin/api/accounts'), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          puid,
          remark: document.getElementById('fRemark').value.trim(),
          creditLimitLi: Math.round(Number(document.getElementById('fLimitYuan').value || 20) * 1000),
          maxDevices: Number(document.getElementById('fMaxDevices').value || 1),
          status: document.getElementById('fStatus').value
        })
      });
      await loadOverview();
    }

    async function resetDevice(puid) {
      if (!confirm('确认重置 PUID ' + puid + ' 的设备绑定吗？')) return;
      await fetch(api('/admin/api/accounts/' + encodeURIComponent(puid) + '/reset-device'), { method: 'POST' });
      await loadOverview();
    }

    async function deleteAccount(puid) {
      if (!confirm('确认删除 PUID ' + puid + ' 吗？')) return;
      await fetch(api('/admin/api/accounts/' + encodeURIComponent(puid)), { method: 'DELETE' });
      await loadOverview();
    }

    async function syncOfficialPricing() {
      const model = document.getElementById('sModel').value.trim();
      const resp = await fetch(api('/admin/api/sync-official-pricing?model=' + encodeURIComponent(model)));
      const data = await resp.json();
      if (!resp.ok || !data.ok) {
        return alert(data.message || '拉取官方价格失败');
      }
      const p = data.pricing;
      document.getElementById('sInputHitYuan').value = (p.inputHitPricePer1mLi / 1000).toFixed(2);
      document.getElementById('sInputYuan').value = (p.inputPricePer1mLi / 1000).toFixed(2);
      document.getElementById('sOutputYuan').value = (p.outputPricePer1mLi / 1000).toFixed(2);
      document.getElementById('sOffpeakPct').value = p.offpeakDiscountPercent;
      document.getElementById('sSearchYuan').value = (p.searchPricePerCallLi / 1000).toFixed(3);
      alert('已拉取官方价格（' + p.matchedTier + '），请核对输入框数值后点击「保存配置」。');
    }

    async function saveSettings() {
      await fetch(api('/admin/api/settings'), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          deepseekModel: document.getElementById('sModel').value.trim(),
          inputHitPricePer1mLi: Math.round(Number(document.getElementById('sInputHitYuan').value || 0.04) * 1000),
          inputPricePer1mLi: Math.round(Number(document.getElementById('sInputYuan').value || 2) * 1000),
          outputPricePer1mLi: Math.round(Number(document.getElementById('sOutputYuan').value || 8) * 1000),
          offpeakDiscountPercent: Number(document.getElementById('sOffpeakPct').value || 50),
          searchPricePerCallLi: Math.round(Number(document.getElementById('sSearchYuan').value || 0.005) * 1000)
        })
      });
      alert('配置已保存');
      await loadOverview();
    }

    async function approveApp(id) {
      await fetch(api('/admin/api/applications/' + id + '/approve'), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ creditLimitLi: 20000, maxDevices: 1 })
      });
      await loadOverview();
    }

    async function rejectApp(id) {
      await fetch(api('/admin/api/applications/' + id + '/reject'), { method: 'POST' });
      await loadOverview();
    }

    function exportCsv() {
      const month = document.getElementById('monthPicker').value;
      location.href = api('/admin/api/export.csv?month=' + encodeURIComponent(month));
    }

    initMonth();
    loadOverview();
  </script>
</body>
</html>`;
}
