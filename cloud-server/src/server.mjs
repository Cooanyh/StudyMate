import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { createCloudDb, getBillingMonth } from './db.mjs';
import {
  answerWithDeepSeek,
  fetchDeepSeekBalance,
  fetchOfficialDeepSeekPricing,
  runWithConcurrency,
  searchDeepSeek
} from './deepseek.mjs';
import { renderAdminHtml } from './adminHtml.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, '..');

function loadEnvFile(envPath) {
  if (!fs.existsSync(envPath)) return;
  const lines = fs.readFileSync(envPath, 'utf8').split(/\r?\n/);
  for (const line of lines) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#')) continue;
    const eqIndex = trimmed.indexOf('=');
    if (eqIndex <= 0) continue;
    const key = trimmed.slice(0, eqIndex).trim();
    const val = trimmed.slice(eqIndex + 1).trim();
    if (!(key in process.env)) {
      process.env[key] = val;
    }
  }
}

loadEnvFile(path.join(rootDir, '.env'));

const PORT = Number(process.env.PORT || 18920);
const HOST = process.env.HOST || '127.0.0.1';
const DEEPSEEK_BASE_URL = process.env.DEEPSEEK_BASE_URL || 'https://api.deepseek.com/v1';
const DEEPSEEK_API_KEY = process.env.DEEPSEEK_API_KEY || '';
const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD || '';
const DATA_DIR = path.resolve(rootDir, process.env.DATA_DIR || './data');

const db = createCloudDb(DATA_DIR, {
  deepseekModel: process.env.DEEPSEEK_MODEL || 'deepseek-chat'
});

function sendJson(res, status, data, extraHeaders = {}) {
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
    ...extraHeaders
  });
  res.end(JSON.stringify(data));
}

function readJsonBody(req, maxBytes = 15 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        reject(new Error('请求体过大'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (chunks.length === 0) return resolve({});
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      } catch {
        reject(new Error('JSON 格式错误'));
      }
    });
    req.on('error', reject);
  });
}

function parseCookies(req) {
  const header = req.headers.cookie || '';
  const map = {};
  for (const part of header.split(';')) {
    const idx = part.indexOf('=');
    if (idx > 0) {
      map[part.slice(0, idx).trim()] = decodeURIComponent(part.slice(idx + 1).trim());
    }
  }
  return map;
}

function requireAdmin(req, res) {
  const cookies = parseCookies(req);
  if (!db.verifyAdminSession(cookies.sm_admin_session)) {
    sendJson(res, 401, { ok: false, message: '未登录或会话已过期' });
    return false;
  }
  return true;
}

function timingSafeEquals(a, b) {
  const bufA = Buffer.from(String(a));
  const bufB = Buffer.from(String(b));
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

const server = http.createServer(async (req, res) => {
  const parsedUrl = new URL(req.url || '/', 'http://127.0.0.1');
  const pathname = parsedUrl.pathname;

  try {
    if (req.method === 'GET' && pathname === '/health') {
      return sendJson(res, 200, { ok: true, service: 'studymate-cloud' });
    }

    if (req.method === 'GET' && pathname === '/v1/cloud/status') {
      const puid = parsedUrl.searchParams.get('puid') || '';
      const deviceId = parsedUrl.searchParams.get('deviceId') || '';
      const deviceToken = req.headers['x-device-token'] || '';
      const settings = db.getSettings();
      if (!puid) {
        return sendJson(res, 400, { ok: false, message: '缺少 puid' });
      }
      const account = db.getAccount(puid);
      const appSummary = db.getApplicationSummary(puid);
      if (!account) {
        return sendJson(res, 200, {
          ok: true,
          authState: 'NOT_AUTHORIZED',
          billingMode: 'POSTPAID',
          isPrepaidSupported: false,
          latestApplicationStatus: appSummary.latestStatus,
          todayApplyCount: appSummary.todayApplyCount,
          settings
        });
      }
      if (account.status !== 'ACTIVE') {
        return sendJson(res, 200, {
          ok: true,
          authState: 'SUSPENDED',
          billingMode: account.billing_mode,
          isPrepaidSupported: false,
          latestApplicationStatus: appSummary.latestStatus,
          todayApplyCount: appSummary.todayApplyCount,
          settings
        });
      }
      const bindings = db.getActiveBindings(puid);
      const matched = bindings.find((b) => b.device_id === deviceId);
      let authState = 'PENDING_BIND';
      if (matched) {
        const check = db.verifyAuthorizedRequest(puid, deviceId, String(deviceToken));
        authState = check.ok ? 'BOUND' : 'DEVICE_MISMATCH';
      } else if (bindings.length >= account.max_devices) {
        authState = 'DEVICE_MISMATCH';
      }
      const monthly = db.getMonthlyUsage(puid);
      return sendJson(res, 200, {
        ok: true,
        authState,
        billingMode: account.billing_mode,
        isPrepaidSupported: false,
        latestApplicationStatus: appSummary.latestStatus,
        todayApplyCount: appSummary.todayApplyCount,
        creditLimitLi: account.credit_limit_li,
        monthlyUsage: monthly,
        settings
      });
    }

    if (req.method === 'POST' && pathname === '/v1/cloud/apply') {
      const body = await readJsonBody(req, 32 * 1024);
      const { puid, name, deviceId, deviceModel } = body;
      if (!puid || !String(puid).trim()) {
        return sendJson(res, 400, { ok: false, message: '缺少 puid' });
      }
      const result = db.createApplication({
        puid,
        name: name || '',
        deviceId: deviceId || '',
        deviceModel: deviceModel || ''
      });
      if (!result.ok) {
        return sendJson(res, result.code === 'RATE_LIMITED' ? 429 : 400, {
          ok: false,
          code: result.code,
          message: result.message
        });
      }
      return sendJson(res, 200, {
        ok: true,
        todayApplyCount: result.todayApplyCount,
        remainingToday: result.remainingToday,
        message: '已提交开通申请，请等待管理员审核'
      });
    }

    if (req.method === 'POST' && pathname === '/v1/cloud/bind') {
      const body = await readJsonBody(req, 64 * 1024);
      const { puid, deviceId, deviceModel, deviceToken } = body;
      if (!puid || !deviceId) {
        return sendJson(res, 400, { ok: false, message: '缺少 puid 或 deviceId' });
      }
      const result = db.bindOrVerifyDevice(puid, deviceId, deviceModel || '', deviceToken || '');
      if (!result.ok) {
        return sendJson(res, 403, { ok: false, code: result.code, message: result.message });
      }
      const monthly = db.getMonthlyUsage(puid);
      return sendJson(res, 200, {
        ok: true,
        isNewBind: result.isNewBind,
        deviceToken: result.deviceToken,
        billingMode: result.account.billing_mode,
        isPrepaidSupported: false,
        creditLimitLi: result.account.credit_limit_li,
        monthlyUsage: monthly,
        settings: db.getSettings()
      });
    }

    if (req.method === 'POST' && pathname === '/v1/cloud/answer') {
      if (!DEEPSEEK_API_KEY) {
        return sendJson(res, 503, { ok: false, message: '服务端尚未配置 DEEPSEEK_API_KEY' });
      }
      const body = await readJsonBody(req, 15 * 1024 * 1024);
      const {
        puid,
        deviceId,
        isWebSearchEnabled = false,
        isVisionEnabled = false,
        questions = []
      } = body;
      const deviceToken = req.headers['x-device-token'] || body.deviceToken || '';
      if (!puid || !deviceId || !Array.isArray(questions) || questions.length === 0) {
        return sendJson(res, 400, { ok: false, message: '请求参数不完整' });
      }
      const auth = db.verifyAuthorizedRequest(puid, deviceId, String(deviceToken));
      if (!auth.ok) {
        return sendJson(res, 403, { ok: false, code: auth.code, message: auth.message });
      }
      const monthlyBefore = db.getMonthlyUsage(puid);
      if (auth.account.credit_limit_li > 0 && monthlyBefore.costLi >= auth.account.credit_limit_li) {
        return sendJson(res, 402, {
          ok: false,
          code: 'CREDIT_LIMIT_EXCEEDED',
          message: '本月后付费预估额度已达上限，请联系管理员调整'
        });
      }

      const settings = db.getSettings();
      const searchMap = new Map();
      let searchCount = 0;

      if (isWebSearchEnabled) {
        const searchItems = await runWithConcurrency(questions, 3, async (q) => {
          const r = await searchDeepSeek(DEEPSEEK_BASE_URL, DEEPSEEK_API_KEY, q.stem || '');
          return { index: q.index, ...r };
        });
        for (const item of searchItems) {
          if (item.billed) searchCount += 1;
          if (item.results.length > 0) {
            searchMap.set(item.index, item.results);
          }
        }
      }

      const aiResult = await answerWithDeepSeek({
        baseUrl: DEEPSEEK_BASE_URL,
        apiKey: DEEPSEEK_API_KEY,
        model: settings.deepseekModel,
        questions,
        searchMap,
        isVisionEnabled: Boolean(isVisionEnabled)
      });

      const costLi = db.calculateCostLi(
        aiResult.promptTokens,
        aiResult.completionTokens,
        searchCount,
        settings,
        aiResult.promptCacheHitTokens || 0
      );

      db.insertLedger({
        puid,
        deviceId,
        model: settings.deepseekModel,
        promptTokens: aiResult.promptTokens,
        completionTokens: aiResult.completionTokens,
        totalTokens: aiResult.totalTokens,
        imageCount: aiResult.imageCount,
        searchCount,
        costLi
      });

      const monthlyAfter = db.getMonthlyUsage(puid);
      const searchResultsByQuestion = {};
      for (const [idx, list] of searchMap.entries()) {
        searchResultsByQuestion[String(idx)] = list;
      }

      return sendJson(res, 200, {
        ok: true,
        model: settings.deepseekModel,
        answers: aiResult.answers,
        searchResultsByQuestion,
        usage: {
          promptTokens: aiResult.promptTokens,
          completionTokens: aiResult.completionTokens,
          totalTokens: aiResult.totalTokens,
          imageCount: aiResult.imageCount,
          searchCount,
          costLi
        },
        monthlyUsage: monthlyAfter
      });
    }

    if (req.method === 'GET' && (pathname === '/admin' || pathname === '/admin/')) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' });
      res.end(renderAdminHtml());
      return;
    }

    if (req.method === 'POST' && pathname === '/admin/api/login') {
      if (!ADMIN_PASSWORD) {
        return sendJson(res, 503, { ok: false, message: '服务端尚未配置 ADMIN_PASSWORD' });
      }
      const body = await readJsonBody(req, 16 * 1024);
      if (!timingSafeEquals(body.password || '', ADMIN_PASSWORD)) {
        return sendJson(res, 401, { ok: false, message: '管理员密码错误' });
      }
      const session = db.createAdminSession();
      return sendJson(
        res,
        200,
        { ok: true },
        {
          'Set-Cookie': `sm_admin_session=${encodeURIComponent(session.rawToken)}; Path=/; HttpOnly; SameSite=Lax; Max-Age=${7 * 24 * 3600}`
        }
      );
    }

    if (req.method === 'POST' && pathname === '/admin/api/logout') {
      const cookies = parseCookies(req);
      db.deleteAdminSession(cookies.sm_admin_session);
      return sendJson(
        res,
        200,
        { ok: true },
        { 'Set-Cookie': 'sm_admin_session=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0' }
      );
    }

    if (req.method === 'GET' && pathname === '/admin/api/overview') {
      if (!requireAdmin(req, res)) return;
      const month = parsedUrl.searchParams.get('month') || getBillingMonth();
      const puid = parsedUrl.searchParams.get('puid') || '';
      return sendJson(res, 200, {
        ok: true,
        month,
        accounts: db.getAllMonthlyUsage(month),
        applications: db.listApplications(80),
        ledger: db.listLedger({ puid, billingMonth: month, limit: 100 }),
        settings: db.getSettings()
      });
    }

    if (req.method === 'POST' && pathname.startsWith('/admin/api/applications/') && pathname.endsWith('/approve')) {
      if (!requireAdmin(req, res)) return;
      const id = pathname.slice('/admin/api/applications/'.length, -'/approve'.length);
      const body = await readJsonBody(req, 16 * 1024);
      const account = db.approveApplication(id, body.creditLimitLi ?? 20000, body.maxDevices ?? 1);
      if (!account) {
        return sendJson(res, 404, { ok: false, message: '申请记录不存在' });
      }
      return sendJson(res, 200, { ok: true, account });
    }

    if (req.method === 'POST' && pathname.startsWith('/admin/api/applications/') && pathname.endsWith('/reject')) {
      if (!requireAdmin(req, res)) return;
      const id = pathname.slice('/admin/api/applications/'.length, -'/reject'.length);
      const ok = db.rejectApplication(id);
      if (!ok) {
        return sendJson(res, 404, { ok: false, message: '申请记录不存在' });
      }
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === 'POST' && pathname === '/admin/api/accounts') {
      if (!requireAdmin(req, res)) return;
      const body = await readJsonBody(req, 32 * 1024);
      if (!body.puid || !String(body.puid).trim()) {
        return sendJson(res, 400, { ok: false, message: '缺少 puid' });
      }
      const account = db.upsertAccount(body);
      return sendJson(res, 200, { ok: true, account });
    }

    if (req.method === 'POST' && pathname.startsWith('/admin/api/accounts/') && pathname.endsWith('/reset-device')) {
      if (!requireAdmin(req, res)) return;
      const puid = decodeURIComponent(
        pathname.slice('/admin/api/accounts/'.length, -'/reset-device'.length)
      );
      const removed = db.resetDeviceBindings(puid);
      return sendJson(res, 200, { ok: true, removed });
    }

    if (req.method === 'DELETE' && pathname.startsWith('/admin/api/accounts/')) {
      if (!requireAdmin(req, res)) return;
      const puid = decodeURIComponent(pathname.slice('/admin/api/accounts/'.length));
      db.deleteAccount(puid);
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === 'POST' && pathname === '/admin/api/settings') {
      if (!requireAdmin(req, res)) return;
      const body = await readJsonBody(req, 16 * 1024);
      const settings = db.updateSettings(body);
      return sendJson(res, 200, { ok: true, settings });
    }

    if (req.method === 'GET' && pathname === '/admin/api/deepseek-balance') {
      if (!requireAdmin(req, res)) return;
      const balance = await fetchDeepSeekBalance(DEEPSEEK_API_KEY);
      return sendJson(res, 200, { ok: true, balance });
    }

    if (req.method === 'GET' && pathname === '/admin/api/sync-official-pricing') {
      if (!requireAdmin(req, res)) return;
      const model = parsedUrl.searchParams.get('model') || db.getSettings().deepseekModel;
      const pricing = await fetchOfficialDeepSeekPricing(model);
      return sendJson(res, 200, { ok: true, pricing });
    }

    if (req.method === 'GET' && pathname === '/admin/api/export.csv') {
      if (!requireAdmin(req, res)) return;
      const month = parsedUrl.searchParams.get('month') || getBillingMonth();
      const rows = db.getAllMonthlyUsage(month);
      const header = 'month,puid,remark,status,request_count,prompt_tokens,completion_tokens,total_tokens,image_count,search_count,cost_yuan';
      const lines = rows.map((r) => [
        month,
        r.puid,
        `"${String(r.remark || '').replace(/"/g, '""')}"`,
        r.status,
        r.requestCount,
        r.promptTokens,
        r.completionTokens,
        r.totalTokens,
        r.imageCount,
        r.searchCount,
        (r.costLi / 1000).toFixed(3)
      ].join(','));
      res.writeHead(200, {
        'Content-Type': 'text/csv; charset=utf-8',
        'Content-Disposition': `attachment; filename="studymate-${month}.csv"`
      });
      res.end('\uFEFF' + [header, ...lines].join('\n'));
      return;
    }

    sendJson(res, 404, { ok: false, message: 'Not Found' });
  } catch (err) {
    sendJson(res, 500, { ok: false, message: err?.message || 'Internal Server Error' });
  }
});

server.listen(PORT, HOST, () => {
  console.log(`studymate-cloud listening on http://${HOST}:${PORT}`);
});
