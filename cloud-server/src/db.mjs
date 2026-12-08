import { DatabaseSync } from 'node:sqlite';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

export function getBillingMonth(ts = Date.now()) {
  const shanghaiMs = ts + 8 * 3600 * 1000;
  const d = new Date(shanghaiMs);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, '0');
  return `${y}-${m}`;
}

export function getShanghaiDate(ts = Date.now()) {
  return new Date(ts + 8 * 3600 * 1000).toISOString().slice(0, 10);
}

export function isPeakTimeShanghai(ts = Date.now()) {
  const d = new Date(ts + 8 * 3600 * 1000);
  const day = d.getUTCDay();
  if (day === 0 || day === 6) return false;
  const hour = d.getUTCHours();
  return (hour >= 9 && hour < 12) || (hour >= 14 && hour < 18);
}

export function sha256(input) {
  return crypto.createHash('sha256').update(String(input)).digest('hex');
}

export function createCloudDb(dataDir, envDefaults = {}) {
  fs.mkdirSync(dataDir, { recursive: true });
  const dbPath = path.join(dataDir, 'studymate.db');
  const db = new DatabaseSync(dbPath);
  db.exec('PRAGMA journal_mode = WAL;');
  db.exec('PRAGMA foreign_keys = ON;');

  db.exec(`
    CREATE TABLE IF NOT EXISTS settings (
      key TEXT PRIMARY KEY,
      value TEXT NOT NULL,
      updated_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS cloud_accounts (
      puid TEXT PRIMARY KEY,
      remark TEXT NOT NULL DEFAULT '',
      billing_mode TEXT NOT NULL DEFAULT 'POSTPAID',
      status TEXT NOT NULL DEFAULT 'ACTIVE',
      credit_limit_li INTEGER NOT NULL DEFAULT 20000,
      max_devices INTEGER NOT NULL DEFAULT 1,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS device_bindings (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      puid TEXT NOT NULL,
      device_id TEXT NOT NULL,
      device_model TEXT NOT NULL DEFAULT '',
      device_token_hash TEXT NOT NULL,
      bound_at INTEGER NOT NULL,
      last_seen_at INTEGER NOT NULL,
      status TEXT NOT NULL DEFAULT 'ACTIVE',
      UNIQUE(puid, device_id)
    );

    CREATE TABLE IF NOT EXISTS usage_ledger (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      puid TEXT NOT NULL,
      device_id TEXT NOT NULL,
      model TEXT NOT NULL,
      prompt_tokens INTEGER NOT NULL,
      completion_tokens INTEGER NOT NULL,
      total_tokens INTEGER NOT NULL,
      image_count INTEGER NOT NULL,
      search_count INTEGER NOT NULL,
      cost_li INTEGER NOT NULL,
      billing_month TEXT NOT NULL,
      created_at INTEGER NOT NULL
    );

    CREATE INDEX IF NOT EXISTS idx_ledger_puid_month ON usage_ledger(puid, billing_month);
    CREATE INDEX IF NOT EXISTS idx_ledger_month ON usage_ledger(billing_month);

    CREATE TABLE IF NOT EXISTS admin_sessions (
      token_hash TEXT PRIMARY KEY,
      expires_at INTEGER NOT NULL,
      created_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS access_applications (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      puid TEXT NOT NULL,
      name TEXT NOT NULL DEFAULT '',
      device_id TEXT NOT NULL DEFAULT '',
      device_model TEXT NOT NULL DEFAULT '',
      apply_date TEXT NOT NULL,
      status TEXT NOT NULL DEFAULT 'PENDING',
      created_at INTEGER NOT NULL,
      handled_at INTEGER
    );

    CREATE INDEX IF NOT EXISTS idx_app_puid_date ON access_applications(puid, apply_date);
  `);

  const now = Date.now();
  const defaultSettings = {
    deepseek_model: envDefaults.deepseekModel || 'deepseek-chat',
    input_hit_price_per_1m_li: '40',
    input_price_per_1m_li: '2000',
    output_price_per_1m_li: '8000',
    offpeak_discount_percent: '50',
    search_price_per_call_li: '5'
  };
  const insertSettingStmt = db.prepare(
    'INSERT OR IGNORE INTO settings (key, value, updated_at) VALUES (?, ?, ?)'
  );
  for (const [key, value] of Object.entries(defaultSettings)) {
    insertSettingStmt.run(key, String(value), now);
  }

  function getSettings() {
    const rows = db.prepare('SELECT key, value FROM settings').all();
    const map = {};
    for (const row of rows) {
      map[row.key] = row.value;
    }
    return {
      deepseekModel: map.deepseek_model || defaultSettings.deepseek_model,
      inputHitPricePer1mLi: Number(map.input_hit_price_per_1m_li || defaultSettings.input_hit_price_per_1m_li),
      inputPricePer1mLi: Number(map.input_price_per_1m_li || defaultSettings.input_price_per_1m_li),
      outputPricePer1mLi: Number(map.output_price_per_1m_li || defaultSettings.output_price_per_1m_li),
      offpeakDiscountPercent: Number(map.offpeak_discount_percent || defaultSettings.offpeak_discount_percent),
      searchPricePerCallLi: Number(map.search_price_per_call_li || defaultSettings.search_price_per_call_li),
      isPeakNow: isPeakTimeShanghai()
    };
  }

  function updateSettings(partial) {
    const ts = Date.now();
    const stmt = db.prepare(
      'INSERT INTO settings (key, value, updated_at) VALUES (?, ?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at'
    );
    if (partial.deepseekModel !== undefined && String(partial.deepseekModel).trim()) {
      stmt.run('deepseek_model', String(partial.deepseekModel).trim(), ts);
    }
    if (partial.inputHitPricePer1mLi !== undefined && Number.isFinite(Number(partial.inputHitPricePer1mLi))) {
      stmt.run('input_hit_price_per_1m_li', String(Math.max(0, Math.round(Number(partial.inputHitPricePer1mLi)))), ts);
    }
    if (partial.inputPricePer1mLi !== undefined && Number.isFinite(Number(partial.inputPricePer1mLi))) {
      stmt.run('input_price_per_1m_li', String(Math.max(0, Math.round(Number(partial.inputPricePer1mLi)))), ts);
    }
    if (partial.outputPricePer1mLi !== undefined && Number.isFinite(Number(partial.outputPricePer1mLi))) {
      stmt.run('output_price_per_1m_li', String(Math.max(0, Math.round(Number(partial.outputPricePer1mLi)))), ts);
    }
    if (partial.offpeakDiscountPercent !== undefined && Number.isFinite(Number(partial.offpeakDiscountPercent))) {
      stmt.run('offpeak_discount_percent', String(Math.min(100, Math.max(10, Math.round(Number(partial.offpeakDiscountPercent))))), ts);
    }
    if (partial.searchPricePerCallLi !== undefined && Number.isFinite(Number(partial.searchPricePerCallLi))) {
      stmt.run('search_price_per_call_li', String(Math.max(0, Math.round(Number(partial.searchPricePerCallLi)))), ts);
    }
    return getSettings();
  }

  function calculateCostLi(promptTokens, completionTokens, searchCount, settings, promptCacheHitTokens = 0, ts = Date.now()) {
    const hitTokens = Math.min(Math.max(0, promptTokens), Math.max(0, promptCacheHitTokens));
    const missTokens = Math.max(0, promptTokens - hitTokens);
    const factor = isPeakTimeShanghai(ts) ? 1 : (Math.max(10, Math.min(100, settings.offpeakDiscountPercent || 50)) / 100);
    const inputHitCost = (hitTokens / 1_000_000) * (settings.inputHitPricePer1mLi || 0) * factor;
    const inputMissCost = (missTokens / 1_000_000) * settings.inputPricePer1mLi * factor;
    const outputCost = (completionTokens / 1_000_000) * settings.outputPricePer1mLi * factor;
    const searchCost = searchCount * settings.searchPricePerCallLi;
    return Math.round(inputHitCost + inputMissCost + outputCost + searchCost);
  }

  function getAccount(puid) {
    return db.prepare('SELECT * FROM cloud_accounts WHERE puid = ?').get(String(puid)) || null;
  }

  function listAccounts() {
    return db.prepare('SELECT * FROM cloud_accounts ORDER BY created_at DESC').all();
  }

  function upsertAccount({ puid, remark = '', billingMode = 'POSTPAID', status = 'ACTIVE', creditLimitLi = 20000, maxDevices = 1 }) {
    const cleanPuid = String(puid).trim();
    const ts = Date.now();
    const normalizedMode = billingMode === 'POSTPAID' ? 'POSTPAID' : 'POSTPAID';
    const normalizedStatus = status === 'SUSPENDED' ? 'SUSPENDED' : 'ACTIVE';
    const limit = Math.max(0, Math.round(Number(creditLimitLi) || 0));
    const devices = Math.max(1, Math.round(Number(maxDevices) || 1));
    db.prepare(`
      INSERT INTO cloud_accounts (puid, remark, billing_mode, status, credit_limit_li, max_devices, created_at, updated_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(puid) DO UPDATE SET
        remark = excluded.remark,
        billing_mode = excluded.billing_mode,
        status = excluded.status,
        credit_limit_li = excluded.credit_limit_li,
        max_devices = excluded.max_devices,
        updated_at = excluded.updated_at
    `).run(cleanPuid, String(remark).trim(), normalizedMode, normalizedStatus, limit, devices, ts, ts);
    return getAccount(cleanPuid);
  }

  function deleteAccount(puid) {
    const cleanPuid = String(puid).trim();
    db.prepare('DELETE FROM device_bindings WHERE puid = ?').run(cleanPuid);
    db.prepare('DELETE FROM cloud_accounts WHERE puid = ?').run(cleanPuid);
  }

  function getActiveBindings(puid) {
    return db.prepare(
      "SELECT id, puid, device_id, device_model, bound_at, last_seen_at, status FROM device_bindings WHERE puid = ? AND status = 'ACTIVE' ORDER BY bound_at ASC"
    ).all(String(puid));
  }

  function resetDeviceBindings(puid) {
    const res = db.prepare('DELETE FROM device_bindings WHERE puid = ?').run(String(puid).trim());
    return res.changes;
  }

  function bindOrVerifyDevice(puid, deviceId, deviceModel = '', providedToken = '') {
    const cleanPuid = String(puid).trim();
    const cleanDeviceId = String(deviceId).trim();
    const account = getAccount(cleanPuid);
    if (!account) {
      return { ok: false, code: 'NOT_AUTHORIZED', message: '当前学习通账号未开通云端后付费权限' };
    }
    if (account.status !== 'ACTIVE') {
      return { ok: false, code: 'SUSPENDED', message: '当前学习通账号云端权限已被暂停' };
    }
    const bindings = getActiveBindings(cleanPuid);
    const existing = db.prepare(
      "SELECT * FROM device_bindings WHERE puid = ? AND device_id = ? AND status = 'ACTIVE'"
    ).get(cleanPuid, cleanDeviceId);

    const ts = Date.now();
    if (existing) {
      if (providedToken && sha256(providedToken) === existing.device_token_hash) {
        db.prepare('UPDATE device_bindings SET last_seen_at = ?, device_model = ? WHERE id = ?')
          .run(ts, String(deviceModel || existing.device_model), existing.id);
        return { ok: true, isNewBind: false, deviceToken: providedToken, account };
      }
      if (!providedToken) {
        return { ok: false, code: 'DEVICE_MISMATCH', message: '该账号已绑定本机，但本地缺少绑定凭证，请在后台重置绑定后重试' };
      }
      return { ok: false, code: 'DEVICE_MISMATCH', message: '设备绑定凭证校验失败' };
    }

    if (bindings.length >= account.max_devices) {
      return { ok: false, code: 'DEVICE_MISMATCH', message: '该学习通账号已绑定其他设备，请联系管理员重置绑定' };
    }

    const rawToken = crypto.randomBytes(32).toString('hex');
    const tokenHash = sha256(rawToken);
    db.prepare(`
      INSERT INTO device_bindings (puid, device_id, device_model, device_token_hash, bound_at, last_seen_at, status)
      VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
      ON CONFLICT(puid, device_id) DO UPDATE SET
        device_model = excluded.device_model,
        device_token_hash = excluded.device_token_hash,
        bound_at = excluded.bound_at,
        last_seen_at = excluded.last_seen_at,
        status = 'ACTIVE'
    `).run(cleanPuid, cleanDeviceId, String(deviceModel || ''), tokenHash, ts, ts);
    return { ok: true, isNewBind: true, deviceToken: rawToken, account };
  }

  function verifyAuthorizedRequest(puid, deviceId, deviceToken) {
    const cleanPuid = String(puid).trim();
    const cleanDeviceId = String(deviceId).trim();
    const account = getAccount(cleanPuid);
    if (!account) {
      return { ok: false, code: 'NOT_AUTHORIZED', message: '当前学习通账号未开通云端后付费权限' };
    }
    if (account.status !== 'ACTIVE') {
      return { ok: false, code: 'SUSPENDED', message: '当前学习通账号云端权限已被暂停' };
    }
    const existing = db.prepare(
      "SELECT * FROM device_bindings WHERE puid = ? AND device_id = ? AND status = 'ACTIVE'"
    ).get(cleanPuid, cleanDeviceId);
    if (!existing || !deviceToken || sha256(deviceToken) !== existing.device_token_hash) {
      return { ok: false, code: 'DEVICE_MISMATCH', message: '设备未绑定或凭证无效，请先绑定设备' };
    }
    db.prepare('UPDATE device_bindings SET last_seen_at = ? WHERE id = ?').run(Date.now(), existing.id);
    return { ok: true, account };
  }

  function getMonthlyUsage(puid, billingMonth = getBillingMonth()) {
    const row = db.prepare(`
      SELECT
        COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
        COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
        COALESCE(SUM(total_tokens), 0) AS total_tokens,
        COALESCE(SUM(image_count), 0) AS image_count,
        COALESCE(SUM(search_count), 0) AS search_count,
        COALESCE(SUM(cost_li), 0) AS cost_li,
        COUNT(*) AS request_count
      FROM usage_ledger
      WHERE puid = ? AND billing_month = ?
    `).get(String(puid), billingMonth);
    return {
      billingMonth,
      promptTokens: Number(row.prompt_tokens || 0),
      completionTokens: Number(row.completion_tokens || 0),
      totalTokens: Number(row.total_tokens || 0),
      imageCount: Number(row.image_count || 0),
      searchCount: Number(row.search_count || 0),
      costLi: Number(row.cost_li || 0),
      requestCount: Number(row.request_count || 0)
    };
  }

  function getAllMonthlyUsage(billingMonth = getBillingMonth()) {
    return db.prepare(`
      SELECT
        a.puid,
        a.remark,
        a.billing_mode,
        a.status,
        a.credit_limit_li,
        a.max_devices,
        COALESCE(SUM(u.prompt_tokens), 0) AS prompt_tokens,
        COALESCE(SUM(u.completion_tokens), 0) AS completion_tokens,
        COALESCE(SUM(u.total_tokens), 0) AS total_tokens,
        COALESCE(SUM(u.image_count), 0) AS image_count,
        COALESCE(SUM(u.search_count), 0) AS search_count,
        COALESCE(SUM(u.cost_li), 0) AS cost_li,
        COUNT(u.id) AS request_count
      FROM cloud_accounts a
      LEFT JOIN usage_ledger u ON a.puid = u.puid AND u.billing_month = ?
      GROUP BY a.puid
      ORDER BY cost_li DESC, a.created_at DESC
    `).all(billingMonth).map((r) => ({
      puid: r.puid,
      remark: r.remark,
      billingMode: r.billing_mode,
      status: r.status,
      creditLimitLi: Number(r.credit_limit_li || 0),
      maxDevices: Number(r.max_devices || 1),
      promptTokens: Number(r.prompt_tokens || 0),
      completionTokens: Number(r.completion_tokens || 0),
      totalTokens: Number(r.total_tokens || 0),
      imageCount: Number(r.image_count || 0),
      searchCount: Number(r.search_count || 0),
      costLi: Number(r.cost_li || 0),
      requestCount: Number(r.request_count || 0),
      bindings: getActiveBindings(r.puid)
    }));
  }

  function insertLedger({
    puid,
    deviceId,
    model,
    promptTokens,
    completionTokens,
    totalTokens,
    imageCount,
    searchCount,
    costLi,
    billingMonth = getBillingMonth()
  }) {
    db.prepare(`
      INSERT INTO usage_ledger (
        puid, device_id, model, prompt_tokens, completion_tokens, total_tokens,
        image_count, search_count, cost_li, billing_month, created_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    `).run(
      String(puid),
      String(deviceId),
      String(model),
      Math.max(0, Math.round(promptTokens)),
      Math.max(0, Math.round(completionTokens)),
      Math.max(0, Math.round(totalTokens)),
      Math.max(0, Math.round(imageCount)),
      Math.max(0, Math.round(searchCount)),
      Math.max(0, Math.round(costLi)),
      billingMonth,
      Date.now()
    );
  }

  function listLedger({ puid = '', billingMonth = getBillingMonth(), limit = 100 } = {}) {
    const safeLimit = Math.min(500, Math.max(1, Number(limit) || 100));
    if (puid) {
      return db.prepare(
        'SELECT * FROM usage_ledger WHERE puid = ? AND billing_month = ? ORDER BY created_at DESC LIMIT ?'
      ).all(String(puid), billingMonth, safeLimit);
    }
    return db.prepare(
      'SELECT * FROM usage_ledger WHERE billing_month = ? ORDER BY created_at DESC LIMIT ?'
    ).all(billingMonth, safeLimit);
  }

  function createAdminSession() {
    const rawToken = crypto.randomBytes(32).toString('hex');
    const nowTs = Date.now();
    const expiresAt = nowTs + 7 * 24 * 3600 * 1000;
    db.prepare('DELETE FROM admin_sessions WHERE expires_at < ?').run(nowTs);
    db.prepare('INSERT INTO admin_sessions (token_hash, expires_at, created_at) VALUES (?, ?, ?)')
      .run(sha256(rawToken), expiresAt, nowTs);
    return { rawToken, expiresAt };
  }

  function verifyAdminSession(rawToken) {
    if (!rawToken) return false;
    const row = db.prepare('SELECT * FROM admin_sessions WHERE token_hash = ?').get(sha256(rawToken));
    if (!row) return false;
    if (row.expires_at < Date.now()) {
      db.prepare('DELETE FROM admin_sessions WHERE token_hash = ?').run(row.token_hash);
      return false;
    }
    return true;
  }

  function deleteAdminSession(rawToken) {
    if (!rawToken) return;
    db.prepare('DELETE FROM admin_sessions WHERE token_hash = ?').run(sha256(rawToken));
  }

  function getApplicationSummary(puid) {
    const cleanPuid = String(puid).trim();
    const today = getShanghaiDate();
    const countRow = db.prepare(
      'SELECT COUNT(*) AS cnt FROM access_applications WHERE puid = ? AND apply_date = ?'
    ).get(cleanPuid, today);
    const latestRow = db.prepare(
      'SELECT status FROM access_applications WHERE puid = ? ORDER BY created_at DESC LIMIT 1'
    ).get(cleanPuid);
    return {
      todayApplyCount: Number(countRow?.cnt || 0),
      latestStatus: latestRow?.status || 'NONE'
    };
  }

  function createApplication({ puid, name = '', deviceId = '', deviceModel = '' }) {
    const cleanPuid = String(puid).trim();
    const cleanName = String(name).trim();
    const existingAccount = getAccount(cleanPuid);
    if (existingAccount && existingAccount.status === 'ACTIVE') {
      return { ok: false, code: 'ALREADY_AUTHORIZED', message: '当前学习通账号已开通云端权限，无需重复申请' };
    }
    const today = getShanghaiDate();
    const countRow = db.prepare(
      'SELECT COUNT(*) AS cnt FROM access_applications WHERE puid = ? AND apply_date = ?'
    ).get(cleanPuid, today);
    const todayCount = Number(countRow?.cnt || 0);
    if (todayCount >= 2) {
      return { ok: false, code: 'RATE_LIMITED', message: '今日申请次数已达上限（每天最多 2 次）' };
    }
    const nowTs = Date.now();
    db.prepare(`
      INSERT INTO access_applications (puid, name, device_id, device_model, apply_date, status, created_at)
      VALUES (?, ?, ?, ?, ?, 'PENDING', ?)
    `).run(cleanPuid, cleanName, String(deviceId).trim(), String(deviceModel).trim(), today, nowTs);
    return {
      ok: true,
      todayApplyCount: todayCount + 1,
      remainingToday: Math.max(0, 2 - (todayCount + 1))
    };
  }

  function listApplications(limit = 50) {
    const safeLimit = Math.min(200, Math.max(1, Number(limit) || 50));
    return db.prepare(
      'SELECT * FROM access_applications ORDER BY CASE WHEN status = \'PENDING\' THEN 0 ELSE 1 END, created_at DESC LIMIT ?'
    ).all(safeLimit);
  }

  function approveApplication(id, creditLimitLi = 20000, maxDevices = 1) {
    const row = db.prepare('SELECT * FROM access_applications WHERE id = ?').get(Number(id));
    if (!row) return null;
    const nowTs = Date.now();
    db.prepare(
      "UPDATE access_applications SET status = 'APPROVED', handled_at = ? WHERE puid = ? AND status = 'PENDING'"
    ).run(nowTs, row.puid);
    const account = upsertAccount({
      puid: row.puid,
      remark: row.name || '',
      billingMode: 'POSTPAID',
      status: 'ACTIVE',
      creditLimitLi,
      maxDevices
    });
    return account;
  }

  function rejectApplication(id) {
    const row = db.prepare('SELECT * FROM access_applications WHERE id = ?').get(Number(id));
    if (!row) return false;
    db.prepare(
      "UPDATE access_applications SET status = 'REJECTED', handled_at = ? WHERE puid = ? AND status = 'PENDING'"
    ).run(Date.now(), row.puid);
    return true;
  }

  return {
    getSettings,
    updateSettings,
    calculateCostLi,
    getAccount,
    listAccounts,
    upsertAccount,
    deleteAccount,
    getActiveBindings,
    resetDeviceBindings,
    bindOrVerifyDevice,
    verifyAuthorizedRequest,
    getMonthlyUsage,
    getAllMonthlyUsage,
    insertLedger,
    listLedger,
    createAdminSession,
    verifyAdminSession,
    deleteAdminSession,
    getApplicationSummary,
    createApplication,
    listApplications,
    approveApplication,
    rejectApplication
  };
}
