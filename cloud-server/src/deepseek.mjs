function cleanQuery(stem) {
  return String(stem || '')
    .replace(/^\d+[.、\s]*/, '')
    .replace(/[（(]\s*(?:单选题|多选题|判断题|填空题|简答题|论述题|案例分析|主题讨论|必答|\d+(?:\.\d+)?分)\s*[)）]/g, '')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 120);
}

export async function searchDeepSeek(baseUrl, apiKey, rawQuery) {
  const query = cleanQuery(rawQuery);
  if (!query) {
    return { results: [], billed: false };
  }
  const url = `${baseUrl.replace(/\/+$/, '')}/tools/search`;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 12000);
  try {
    const resp = await fetch(url, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${apiKey}`,
        'Content-Type': 'application/json'
      },
      body: JSON.stringify({
        query,
        count: 5,
        need_content: false
      }),
      signal: controller.signal
    });
    if (!resp.ok) {
      return { results: [], billed: false };
    }
    const json = await resp.json();
    const rawList = Array.isArray(json.results) ? json.results : [];
    const results = rawList.slice(0, 5).map((item) => ({
      title: String(item.title || '').trim(),
      url: String(item.url || '').trim(),
      snippet: String(item.summary || item.snippet || '').trim().slice(0, 260),
      source: 'DeepSeek'
    })).filter((item) => item.title || item.snippet);
    return {
      results,
      billed: results.length > 0
    };
  } catch {
    return { results: [], billed: false };
  } finally {
    clearTimeout(timer);
  }
}

export async function runWithConcurrency(items, concurrency, worker) {
  const results = new Array(items.length);
  let cursor = 0;
  async function runner() {
    while (true) {
      const idx = cursor++;
      if (idx >= items.length) break;
      results[idx] = await worker(items[idx], idx);
    }
  }
  const workers = Array.from({ length: Math.min(concurrency, Math.max(1, items.length)) }, () => runner());
  await Promise.all(workers);
  return results;
}

function stripCodeFence(text) {
  const trimmed = String(text || '').trim();
  const match = trimmed.match(/```(?:json)?\s*([\s\S]*?)```/i);
  return (match ? match[1] : trimmed).trim();
}

export async function answerWithDeepSeek({
  baseUrl,
  apiKey,
  model,
  questions,
  searchMap,
  isVisionEnabled
}) {
  const url = `${baseUrl.replace(/\/+$/, '')}/chat/completions`;
  const systemPrompt = [
    '你是一个严谨的高校课程学习助手。请根据题目类型和内容，直接给出最准确的答案。',
    '输出要求：严格返回 JSON 数组，不要有任何多余解释、前缀或后缀，格式为 [{"index":1,"answer":"答案内容"}]。',
    '各题型答案格式要求：',
    '1. 单选题：仅返回正确选项内容或大写字母（如 "A" 或完整选项文本，优先与选项文本一致）。',
    '2. 多选题：返回所有正确选项字母拼接或用英文逗号分隔（如 "A,C,D"）。',
    '3. 判断题：返回 "正确" 或 "错误"。',
    '4. 填空题：如有多个空，按顺序用 "|||" 分隔每个空的答案。',
    '5. 简答/论述/讨论题：给出条理清晰、精炼准确的完整作答。'
  ].join('\n');

  const userParts = [];
  let imageCount = 0;
  let promptCharCount = systemPrompt.length;

  for (const q of questions) {
    const lines = [`【第${q.index}题】（${q.type || '未知题型'}）\n题干：${q.stem || ''}`];
    if (Array.isArray(q.options) && q.options.length > 0) {
      lines.push(`选项：\n${q.options.join('\n')}`);
    }
    const refs = searchMap.get(q.index);
    if (refs && refs.length > 0) {
      lines.push(`联网参考：\n${refs.map((r, i) => `${i + 1}. ${r.title}: ${r.snippet}`).join('\n')}`);
    }
    const textChunk = lines.join('\n');
    promptCharCount += textChunk.length;
    userParts.push({ type: 'text', text: textChunk });

    if (isVisionEnabled && Array.isArray(q.images)) {
      for (const dataUri of q.images.slice(0, 3)) {
        if (typeof dataUri === 'string' && dataUri.startsWith('data:image/')) {
          imageCount += 1;
          userParts.push({
            type: 'image_url',
            image_url: { url: dataUri }
          });
        }
      }
    }
  }

  const bodyPayload = {
    model,
    temperature: 0.2,
    messages: [
      { role: 'system', content: systemPrompt },
      {
        role: 'user',
        content: imageCount > 0 ? userParts : userParts.map((p) => p.text).join('\n\n')
      }
    ]
  };

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 150000);
  try {
    const resp = await fetch(url, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${apiKey}`,
        'Content-Type': 'application/json'
      },
      body: JSON.stringify(bodyPayload),
      signal: controller.signal
    });
    const rawText = await resp.text();
    if (!resp.ok) {
      throw new Error(`上游模型请求失败 (${resp.status}): ${rawText.slice(0, 200)}`);
    }
    const json = JSON.parse(rawText);
    const content = json?.choices?.[0]?.message?.content || '';
    const cleaned = stripCodeFence(content);
    const parsed = JSON.parse(cleaned);
    if (!Array.isArray(parsed)) {
      throw new Error('模型返回格式非 JSON 数组');
    }
    const answers = parsed.map((item) => ({
      index: Number(item.index),
      answer: String(item.answer ?? '').trim()
    })).filter((item) => Number.isFinite(item.index));

    const usage = json?.usage || null;
    const promptTokens = Number.isFinite(Number(usage?.prompt_tokens))
      ? Number(usage.prompt_tokens)
      : Math.ceil(promptCharCount * 0.7) + imageCount * 600;
    const promptCacheHitTokens = Number.isFinite(Number(usage?.prompt_cache_hit_tokens))
      ? Number(usage.prompt_cache_hit_tokens)
      : 0;
    const completionTokens = Number.isFinite(Number(usage?.completion_tokens))
      ? Number(usage.completion_tokens)
      : Math.ceil(content.length * 0.7);
    const totalTokens = Number.isFinite(Number(usage?.total_tokens))
      ? Number(usage.total_tokens)
      : promptTokens + completionTokens;

    return {
      answers,
      imageCount,
      promptTokens,
      promptCacheHitTokens,
      completionTokens,
      totalTokens
    };
  } finally {
    clearTimeout(timer);
  }
}

export async function fetchDeepSeekBalance(apiKey) {
  if (!apiKey) {
    throw new Error('服务端尚未配置 DEEPSEEK_API_KEY');
  }
  const resp = await fetch('https://api.deepseek.com/user/balance', {
    headers: { Authorization: `Bearer ${apiKey}` }
  });
  if (!resp.ok) {
    throw new Error(`查询 DeepSeek 余额失败 (${resp.status})`);
  }
  const json = await resp.json();
  const cny = (json.balance_infos || []).find((b) => b.currency === 'CNY') || (json.balance_infos || [])[0] || {};
  return {
    isAvailable: Boolean(json.is_available),
    currency: cny.currency || 'CNY',
    totalBalance: String(cny.total_balance || '0.00'),
    grantedBalance: String(cny.granted_balance || '0.00'),
    toppedUpBalance: String(cny.topped_up_balance || '0.00')
  };
}

export async function fetchOfficialDeepSeekPricing(targetModel = 'deepseek-chat') {
  const resp = await fetch('https://api-docs.deepseek.com/zh-cn/quick_start/pricing');
  if (!resp.ok) {
    throw new Error(`拉取 DeepSeek 官方定价页失败 (${resp.status})`);
  }
  const html = await resp.text();
  const text = html
    .replace(/<script[\s\S]*?<\/script>/gi, ' ')
    .replace(/<style[\s\S]*?<\/style>/gi, ' ')
    .replace(/<[^>]+>/g, ' ')
    .replace(/&nbsp;/gi, ' ')
    .replace(/&amp;/gi, '&')
    .replace(/\s+/g, ' ');

  const hitMatch = text.match(/缓存命中[）)]\s*空闲时段\s*([\d.]+)\s*元\s*([\d.]+)\s*元\s*高峰时段\s*([\d.]+)\s*元\s*([\d.]+)\s*元/);
  const missMatch = text.match(/缓存未命中[）)]\s*空闲时段\s*([\d.]+)\s*元\s*([\d.]+)\s*元\s*高峰时段\s*([\d.]+)\s*元\s*([\d.]+)\s*元/);
  const outMatch = text.match(/百万tokens输出\s*空闲时段\s*([\d.]+)\s*元\s*([\d.]+)\s*元\s*高峰时段\s*([\d.]+)\s*元\s*([\d.]+)\s*元/);
  const searchMatch = text.match(/Search\s*API（文字）\s*每\s*1,000\s*次成功请求\s*([\d.]+)\s*元/);

  if (!hitMatch || !missMatch || !outMatch) {
    throw new Error('未能解析官方定价表格，可能页面结构已调整');
  }

  const isPro = String(targetModel).toLowerCase().includes('pro');
  const colIdx = isPro ? 4 : 3;
  const hitPeakYuan = Number(hitMatch[colIdx]);
  const missPeakYuan = Number(missMatch[colIdx]);
  const outPeakYuan = Number(outMatch[colIdx]);
  const searchPer1kYuan = searchMatch ? Number(searchMatch[1]) : 5;

  if (![hitPeakYuan, missPeakYuan, outPeakYuan, searchPer1kYuan].every((n) => Number.isFinite(n) && n >= 0)) {
    throw new Error('解析到的官方价格数值异常');
  }

  return {
    sourceUrl: 'https://api-docs.deepseek.com/zh-cn/quick_start/pricing',
    matchedTier: isPro ? 'deepseek-v4-pro' : 'deepseek-flash / deepseek-chat',
    inputHitPricePer1mLi: Math.round(hitPeakYuan * 1000),
    inputPricePer1mLi: Math.round(missPeakYuan * 1000),
    outputPricePer1mLi: Math.round(outPeakYuan * 1000),
    offpeakDiscountPercent: 50,
    searchPricePerCallLi: Math.round(searchPer1kYuan)
  };
}
