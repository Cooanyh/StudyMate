package xin.coren.studymate.ui.feature.study

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.alibaba.fastjson2.JSON
import com.alibaba.fastjson2.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import xin.coren.studymate.R
import xin.coren.studymate.data.ai.AiChannelMode
import xin.coren.studymate.data.ai.AiSearchMode
import xin.coren.studymate.data.ai.AiSearchResultItem
import xin.coren.studymate.data.ai.AnsweredQuestion
import xin.coren.studymate.data.ai.CachedAiAnswerEntry
import xin.coren.studymate.data.ai.StudyAiHelper
import xin.coren.studymate.data.auth.StudyHttpClient
import xin.coren.studymate.data.study.StudyTaskHelper
import xin.coren.studymate.data.ai.CloudPricingInfo
import xin.coren.studymate.data.ai.ExtractedQuestion
import xin.coren.studymate.ui.feature.study.AiConfigDialog
import xin.coren.studymate.ui.components.StudyAlertDialog
import xin.coren.studymate.ui.components.IosBadge
import xin.coren.studymate.ui.components.IosNavigationBar
import xin.coren.studymate.ui.theme.LocalIosColors
import xin.coren.studymate.core.LocalSnackbarHostState
import xin.coren.studymate.core.displaySnackbar
import androidx.core.net.toUri
import kotlin.coroutines.resume
import kotlin.random.Random

@Serializable
data class StudyWebViewDestination(
    val title: String,
    val url: String
)

private const val JS_EXTRACT_QUESTIONS = """
(function() {
  function getDocs() {
    var docs = [document];
    try {
      var frames = document.querySelectorAll('iframe');
      for (var i = 0; i < frames.length; i++) {
        try {
          if (frames[i].contentDocument) docs.push(frames[i].contentDocument);
        } catch (e) {}
      }
    } catch (e) {}
    return docs;
  }
  function clean(s) {
    return (s || '').replace(/\s+/g, ' ').trim();
  }
  function findLeafQuestions(doc) {
    var priorityGroups = [
      'div.questionLi',
      '.question-item',
      '.singleQuesId, .SingleQuesId, .TiMu',
      '.ques_item, .question_item, .topic_item, .que_item, .questionBox, .single_ques, .quiz_item, .question_box, .wenjuan_item, .wj_item, .quesItem, .questionWrap, .topicItem, div[questionid], li[questionid], div[data-questionid], div[id^="question_"], div[id^="sigleQuestionDiv_"]'
    ];
    for (var pg = 0; pg < priorityGroups.length; pg++) {
      var raw = doc.querySelectorAll(priorityGroups[pg]);
      if (!raw || raw.length === 0) continue;
      var out = [];
      for (var i = 0; i < raw.length; i++) {
        var el = raw[i];
        var isNested = false;
        for (var j = 0; j < raw.length; j++) {
          if (i !== j && raw[j].contains(el)) {
            isNested = true;
            break;
          }
        }
        if (isNested) continue;
        if (!clean(el.innerText) && !el.querySelector('img')) continue;
        out.push(el);
      }
      if (out.length > 0) return out;
    }
    var seen = [];
    var inputs = doc.querySelectorAll('input[type="radio"], input[type="checkbox"], select, textarea, input[type="text"], input[type="number"]');
    for (var j = 0; j < inputs.length; j++) {
      var inp = inputs[j];
      if (inp.type === 'hidden') continue;
      if ((inp.tagName === 'TEXTAREA' || inp.type === 'text' || inp.type === 'number') && inp.offsetParent === null) continue;
      if (inp.closest && inp.closest('.noticeDetail_editContainer, .replyEdit, .search, .searchBox')) continue;
      var box = inp.closest ? inp.closest('.question, .ques, .topic, .item, .card, li, section, form > div') : null;
      if (!box) box = inp.parentElement && inp.parentElement.parentElement;
      if (!box || seen.indexOf(box) >= 0) continue;
      if (!clean(box.innerText)) continue;
      seen.push(box);
    }
    if (seen.length > 0) return seen;
    var choiceBlocks = doc.querySelectorAll('.stem_answer, .optionList, .options, .ques_option, .optionBox');
    for (var k = 0; k < choiceBlocks.length; k++) {
      var cb = choiceBlocks[k];
      var parentBox = cb.parentElement || cb;
      if (seen.indexOf(parentBox) < 0 && clean(parentBox.innerText)) {
        seen.push(parentBox);
      }
    }
    return seen;
  }
  function filterTopOptionNodes(nodeList) {
    var arr = [];
    for (var i = 0; i < nodeList.length; i++) {
      var node = nodeList[i];
      if (!clean(node.innerText) && !node.querySelector('img')) continue;
      arr.push(node);
    }
    var out = [];
    for (var j = 0; j < arr.length; j++) {
      var cur = arr[j];
      var isChild = false;
      for (var k = 0; k < arr.length; k++) {
        if (k !== j && arr[k].contains(cur)) {
          isChild = true;
          break;
        }
      }
      if (!isChild && out.indexOf(cur) < 0) out.push(cur);
    }
    return out;
  }
  function findOptionElements(el) {
    var groups = [
      '.answerBg',
      '.option-list > li',
      '.stem_answer > .answer_p, .stem_answer > div, .stem_answer > li',
      '.mark_letter li, .Zy_ulTop li',
      '.option_item, .option-item, .optionItem, .choice_item, .choice-item, .answer_item, .answer-item, .select_item, .option',
      '.optionList > li, .options > li, .ques_option > li, .optionBox > div, .optionBox > li, ul.answer_ul > li',
      '[onclick*="select"], [onclick*="choose"], [onclick*="Option"], [onclick*="option"], [onclick*="Answer"], [onclick*="answer"]',
      'label'
    ];
    for (var g = 0; g < groups.length; g++) {
      var found = filterTopOptionNodes(el.querySelectorAll(groups[g]));
      if (found.length > 0) return found;
    }
    var rawInputs = el.querySelectorAll('input[type="radio"], input[type="checkbox"]');
    var fallback = [];
    for (var r = 0; r < rawInputs.length; r++) {
      var wrap = (rawInputs[r].closest && rawInputs[r].closest('label, li, div, p')) || rawInputs[r].parentElement;
      if (wrap && clean(wrap.innerText) && fallback.indexOf(wrap) < 0) {
        fallback.push(wrap);
      }
    }
    return fallback;
  }
  function collectImages(container) {
    if (!container) return [];
    var imgs = container.querySelectorAll('img');
    var seen = {};
    var out = [];
    for (var k = 0; k < imgs.length; k++) {
      var img = imgs[k];
      var src = (img.getAttribute('data-original') || img.getAttribute('ori-src') || img.src || '').trim();
      if (!src) continue;
      var lower = src.toLowerCase();
      if (lower.indexOf('verifycode') >= 0 || lower.indexOf('captcha') >= 0 || lower.indexOf('avatar') >= 0 || lower.indexOf('photo.chaoxing.com') >= 0 || lower.indexOf('logo') >= 0 || lower.indexOf('blank.gif') >= 0 || lower.indexOf('spacer') >= 0) continue;
      if (img.classList && img.classList.contains('noticeDetail_avatar')) continue;
      if (img.naturalWidth > 0 && img.naturalWidth < 28 && img.naturalHeight > 0 && img.naturalHeight < 28) continue;
      if (src.indexOf('//') === 0) src = 'https:' + src;
      if (!seen[src]) {
        seen[src] = true;
        out.push(src);
      }
    }
    return out;
  }
  var result = [];
  var docs = getDocs();
  for (var d = 0; d < docs.length; d++) {
    var doc = docs[d];
    var items = findLeafQuestions(doc);
    if (!items || items.length === 0) continue;
    for (var i = 0; i < items.length; i++) {
      var el = items[i];
      var typeEl = el.querySelector('.grey-text, .colorShallow, .tit, .type_tit, .ques_type, .q_type');
      var typeNameInput = el.querySelector('input[name^="typeName"]');
      var typeAttr = (el.getAttribute('typename') || el.getAttribute('typeName') || (typeNameInput && typeNameInput.value) || '').trim();
      var typeText = clean(typeEl ? typeEl.innerText : '') + ' ' + typeAttr;
      var stemEl = el.querySelector('.mark_name, .html-content-box, .question-name, .Zy_TItle .clearfix, .ques_title, .question_title, .topic_title, .stem_txt, .stem, .questionName, .q_title, .tit, h3, h4, p');
      var stemText = clean(stemEl ? stemEl.innerText : '') || clean(el.innerText);
      var qType = '简答';
      var fullHint = typeText + ' ' + stemText;
      var hasLineBoxes = !!el.querySelector('.line_answer_ct, .thirdUlList, .line_wid_half');
      var isWordBank = fullHint.indexOf('选词填空') >= 0 || fullHint.indexOf('拖拽到方框') >= 0 || (clean(el.innerText).indexOf('拖拽到方框') >= 0);
      if (fullHint.indexOf('连线') >= 0 || hasLineBoxes) {
        qType = '连线';
        var lineParts = [];
        var lineNodes = el.querySelectorAll('.mark_name, .line_wid_half.fl, .line_wid_half.fr, .firstUlList, .secondUlList');
        for (var lp = 0; lp < lineNodes.length; lp++) {
          var lpt = clean(lineNodes[lp].innerText);
          if (lpt && lineParts.indexOf(lpt) < 0) lineParts.push(lpt);
        }
        if (lineParts.length > 0) stemText = lineParts.join(' | ');
      } else if (isWordBank) {
        qType = '选词填空';
        var cloneEl = el.cloneNode(true);
        var blankSel = cloneEl.querySelectorAll('.fillBlank, .dragBlank, .wordBlank, .blank, .dropBox, .blankBox, [data-blank], [ondrop], .stem_blank, input[type="text"], span[class*="blank"], div[class*="blank"]');
        for (var bs = 0; bs < blankSel.length; bs++) {
          if (blankSel[bs].tagName === 'INPUT') {
            var rep = doc.createTextNode(' [____] ');
            blankSel[bs].parentNode && blankSel[bs].parentNode.replaceChild(rep, blankSel[bs]);
          } else if (!clean(blankSel[bs].innerText)) {
            blankSel[bs].textContent = ' [____] ';
          }
        }
        stemText = clean(cloneEl.innerText) || clean(el.innerText);
      } else if (fullHint.indexOf('单选') >= 0 || (el.classList && el.classList.contains('single-choice'))) qType = '单选';
      else if (fullHint.indexOf('多选') >= 0 || (el.classList && el.classList.contains('multiple-choice'))) qType = '多选';
      else if (fullHint.indexOf('判断') >= 0) qType = '判断';
      else if (fullHint.indexOf('填空') >= 0) qType = '填空';
      else if (el.querySelectorAll('input[type="checkbox"]').length > 1) qType = '多选';
      else if (el.querySelectorAll('input[type="radio"], .answerBg').length >= 2) qType = '单选';
      var opts = [];
      if (qType === '选词填空') {
        var chipNodes = el.querySelectorAll('[draggable="true"], .wordItem, .dragItem, .optionWord, .word_item, .drag_item, .selectWord li, .selectWord span, .wordBox span, .wordBox div, .wordList li, .wordList span');
        for (var ci = 0; ci < chipNodes.length; ci++) {
          var ct = clean(chipNodes[ci].innerText);
          if (ct && ct.length <= 40 && opts.indexOf(ct) < 0) opts.push(ct);
        }
      } else if (qType !== '连线') {
        var optEls = findOptionElements(el);
        for (var j = 0; j < optEls.length; j++) {
          var optNode = optEls[j];
          var letterEl = optNode.querySelector('.option-letter');
          var resultEl = optNode.querySelector('.option-result');
          var ot = (letterEl && resultEl) ? clean(letterEl.innerText) + '. ' + clean(resultEl.innerText) : clean(optNode.innerText);
          if (!ot) continue;
          if (!/^[A-Z][\s.、:：)]/i.test(ot)) {
            ot = String.fromCharCode(65 + opts.length) + '. ' + ot;
          }
          opts.push(ot);
        }
        if (opts.length === 0) {
          var selEl = el.querySelector('select');
          if (selEl && selEl.options) {
            for (var sIdx = 0; sIdx < selEl.options.length; sIdx++) {
              var sTxt = clean(selEl.options[sIdx].text);
              if (!sTxt || sTxt.indexOf('请选择') >= 0) continue;
              opts.push(String.fromCharCode(65 + opts.length) + '. ' + sTxt);
            }
            if (opts.length > 0) qType = '单选';
          }
        }
        if (qType === '简答' && opts.length >= 2) {
          qType = el.querySelectorAll('input[type="checkbox"]').length > 1 ? '多选' : '单选';
        }
      }
      result.push({
        index: result.length,
        type: qType,
        stem: stemText.slice(0, 900),
        options: opts,
        images: collectImages(el)
      });
    }
    if (result.length > 0) break;
  }
  if (result.length === 0) {
    for (var d = 0; d < docs.length; d++) {
      var doc = docs[d];
      var hasEditor = !!doc.querySelector('.noticeDetail_editContainer .replyEdit textarea, .replyEdit textarea, textarea[placeholder*="回复"], textarea, [contenteditable="true"], .edui-editor');
      if (!hasEditor) continue;
      var titleEl = doc.querySelector('#bbsTopicDetail .noticeDetail_title, .topicTitle, .discussTitle, .theme_title, .bbs_title');
      var bodyEl = doc.querySelector('#bbsTopicDetail .richText, #bbsTopicDetail .richtext, #bbsTopicDetail .noticeDetail_content, .topicContent, .discussContent, .bbs_content');
      var tTitle = clean(titleEl ? titleEl.innerText : '');
      var tBody = clean(bodyEl ? bodyEl.innerText : '');
      var topicText = '';
      if (tTitle && tBody && tBody.indexOf(tTitle) < 0) {
        topicText = tTitle + '\n' + tBody;
      } else {
        topicText = tBody || tTitle;
      }
      if (!topicText) {
        var fallbackEl = doc.querySelector('.title, h2, h3');
        topicText = clean(fallbackEl ? fallbackEl.innerText : '');
      }
      if (topicText) {
        result.push({
          index: 0,
          type: '主题讨论',
          stem: topicText.slice(0, 800),
          options: [],
          images: bodyEl ? collectImages(bodyEl) : []
        });
        break;
      }
    }
  }
  return JSON.stringify(result);
})();
"""

private fun buildFillSingleAnswerJs(ans: AnsweredQuestion): String {
    val itemJson = JSONObject().apply {
        put("index", ans.index)
        put("answer", ans.answer)
    }
    val jsonLiteral = JSON.toJSONString(itemJson.toJSONString())
    return """
(function() {
  var item = JSON.parse($jsonLiteral);
  function getDocs() {
    var docs = [document];
    try {
      var frames = document.querySelectorAll('iframe');
      for (var i = 0; i < frames.length; i++) {
        try {
          if (frames[i].contentDocument) docs.push(frames[i].contentDocument);
        } catch (e) {}
      }
    } catch (e) {}
    return docs;
  }
  function clean(s) {
    return (s || '').replace(/\s+/g, ' ').trim();
  }
  function findLeafQuestions(doc) {
    var priorityGroups = [
      'div.questionLi',
      '.question-item',
      '.singleQuesId, .SingleQuesId, .TiMu',
      '.ques_item, .question_item, .topic_item, .que_item, .questionBox, .single_ques, .quiz_item, .question_box, .wenjuan_item, .wj_item, .quesItem, .questionWrap, .topicItem, div[questionid], li[questionid], div[data-questionid], div[id^="question_"], div[id^="sigleQuestionDiv_"]'
    ];
    for (var pg = 0; pg < priorityGroups.length; pg++) {
      var raw = doc.querySelectorAll(priorityGroups[pg]);
      if (!raw || raw.length === 0) continue;
      var out = [];
      for (var i = 0; i < raw.length; i++) {
        var el = raw[i];
        var isNested = false;
        for (var j = 0; j < raw.length; j++) {
          if (i !== j && raw[j].contains(el)) {
            isNested = true;
            break;
          }
        }
        if (isNested) continue;
        if (!clean(el.innerText) && !el.querySelector('img')) continue;
        out.push(el);
      }
      if (out.length > 0) return out;
    }
    var seen = [];
    var inputs = doc.querySelectorAll('input[type="radio"], input[type="checkbox"], select, textarea, input[type="text"], input[type="number"]');
    for (var j = 0; j < inputs.length; j++) {
      var inp = inputs[j];
      if (inp.type === 'hidden') continue;
      if ((inp.tagName === 'TEXTAREA' || inp.type === 'text' || inp.type === 'number') && inp.offsetParent === null) continue;
      if (inp.closest && inp.closest('.noticeDetail_editContainer, .replyEdit, .search, .searchBox')) continue;
      var box = inp.closest ? inp.closest('.question, .ques, .topic, .item, .card, li, section, form > div') : null;
      if (!box) box = inp.parentElement && inp.parentElement.parentElement;
      if (!box || seen.indexOf(box) >= 0) continue;
      if (!clean(box.innerText)) continue;
      seen.push(box);
    }
    if (seen.length > 0) return seen;
    var choiceBlocks = doc.querySelectorAll('.stem_answer, .optionList, .options, .ques_option, .optionBox');
    for (var k = 0; k < choiceBlocks.length; k++) {
      var cb = choiceBlocks[k];
      var parentBox = cb.parentElement || cb;
      if (seen.indexOf(parentBox) < 0 && clean(parentBox.innerText)) {
        seen.push(parentBox);
      }
    }
    return seen;
  }
  function filterTopOptionNodes(nodeList) {
    var arr = [];
    for (var i = 0; i < nodeList.length; i++) {
      var node = nodeList[i];
      if (!clean(node.innerText) && !node.querySelector('img')) continue;
      arr.push(node);
    }
    var out = [];
    for (var j = 0; j < arr.length; j++) {
      var cur = arr[j];
      var isChild = false;
      for (var k = 0; k < arr.length; k++) {
        if (k !== j && arr[k].contains(cur)) {
          isChild = true;
          break;
        }
      }
      if (!isChild && out.indexOf(cur) < 0) out.push(cur);
    }
    return out;
  }
  function findOptionElements(el) {
    var groups = [
      '.answerBg',
      '.option-list > li',
      '.stem_answer > .answer_p, .stem_answer > div, .stem_answer > li',
      '.mark_letter li, .Zy_ulTop li',
      '.option_item, .option-item, .optionItem, .choice_item, .choice-item, .answer_item, .answer-item, .select_item, .option',
      '.optionList > li, .options > li, .ques_option > li, .optionBox > div, .optionBox > li, ul.answer_ul > li',
      '[onclick*="select"], [onclick*="choose"], [onclick*="Option"], [onclick*="option"], [onclick*="Answer"], [onclick*="answer"]',
      'label'
    ];
    for (var g = 0; g < groups.length; g++) {
      var found = filterTopOptionNodes(el.querySelectorAll(groups[g]));
      if (found.length > 0) return found;
    }
    var rawInputs = el.querySelectorAll('input[type="radio"], input[type="checkbox"]');
    var fallback = [];
    for (var r = 0; r < rawInputs.length; r++) {
      var wrap = (rawInputs[r].closest && rawInputs[r].closest('label, li, div, p')) || rawInputs[r].parentElement;
      if (wrap && clean(wrap.innerText) && fallback.indexOf(wrap) < 0) {
        fallback.push(wrap);
      }
    }
    return fallback;
  }
  function isOptionSelected(opt) {
    if (!opt) return false;
    if (opt.classList.contains('check_answer') || opt.classList.contains('check_answer_dx') || opt.classList.contains('active') || opt.classList.contains('selected')) return true;
    return !!opt.querySelector('[class*="check_answer"], input:checked');
  }
  function clickQuestionSaveButtons(rootEl) {
    if (!rootEl) return;
    var scopes = [rootEl];
    if (rootEl.parentElement) scopes.push(rootEl.parentElement);
    var clicked = [];
    for (var s = 0; s < scopes.length; s++) {
      var scope = scopes[s];
      var btns = scope.querySelectorAll('[onclick*="saveQuestion"], [onclick*="saveSingle"], .saveQuestion, .saveBtn, a, button, input[type="button"], span[onclick]');
      var foundInScope = false;
      for (var b = 0; b < btns.length; b++) {
        var btn = btns[b];
        if (clicked.indexOf(btn) >= 0) continue;
        if (btn.offsetParent === null && !btn.getAttribute('onclick')) continue;
        var onclickAttr = btn.getAttribute('onclick') || '';
        var btnText = clean(btn.innerText || btn.value || '');
        var isSaveBtn = /saveQuestion|saveSingle/i.test(onclickAttr) ||
          btn.classList.contains('saveQuestion') ||
          btn.classList.contains('saveBtn') ||
          btnText === '保存' ||
          btnText === '保存答案' ||
          btnText === '确认保存';
        if (isSaveBtn) {
          try {
            btn.click();
            clicked.push(btn);
            foundInScope = true;
          } catch (e) {}
        }
      }
      if (foundInScope) break;
    }
  }
  var docs = getDocs();
  var targetDoc = document;
  var items = [];
  for (var d = 0; d < docs.length; d++) {
    var list = findLeafQuestions(docs[d]);
    if (list && list.length > 0) {
      targetDoc = docs[d];
      items = list;
      break;
    }
  }
  var ansStr = (item.answer || '').trim();
  if (!ansStr) return 0;
  var el = items[item.index];
  if (!el && item.index === 0) {
    for (var d = 0; d < docs.length; d++) {
      var dDoc = docs[d];
      var replyTa = dDoc.querySelector('.noticeDetail_editContainer .replyEdit textarea, .replyEdit textarea, textarea[placeholder*="回复"]');
      if (replyTa) {
        try { replyTa.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (e) {}
        try { replyTa.focus(); } catch (e) {}
        var dWin = dDoc.defaultView || window;
        var proto = dWin.HTMLTextAreaElement && dWin.HTMLTextAreaElement.prototype;
        var desc = proto && Object.getOwnPropertyDescriptor(proto, 'value');
        if (desc && desc.set) desc.set.call(replyTa, ansStr);
        else replyTa.value = ansStr;
        replyTa.dispatchEvent(new Event('input', { bubbles: true }));
        replyTa.dispatchEvent(new Event('change', { bubbles: true }));
        replyTa.dispatchEvent(new Event('keyup', { bubbles: true }));
        replyTa.dispatchEvent(new Event('blur', { bubbles: true }));
        return 1;
      }
      var ce = dDoc.querySelector('.noticeDetail_editContainer [contenteditable="true"], .replyEdit [contenteditable="true"]');
      if (ce) {
        try { ce.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (e) {}
        try { ce.focus(); } catch (e) {}
        ce.innerText = ansStr;
        ce.dispatchEvent(new Event('input', { bubbles: true }));
        ce.dispatchEvent(new Event('change', { bubbles: true }));
        ce.dispatchEvent(new Event('blur', { bubbles: true }));
        return 1;
      }
    }
    for (var d = 0; d < docs.length; d++) {
      if (docs[d].querySelector('textarea, [contenteditable="true"], .edui-editor')) {
        targetDoc = docs[d];
        el = docs[d].body;
        break;
      }
    }
  }
  if (!el) return 0;
  try { el.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch (e) {}
  var lineBoxes = el.querySelectorAll('.line_answer_ct .selectBox');
  if (lineBoxes && lineBoxes.length > 0) {
    var rawLineParts = ansStr.indexOf('|||') >= 0 ? ansStr.split('|||') : (ansStr.match(/[A-Z]/gi) || []);
    var lineMatched = 0;
    for (var li = 0; li < lineBoxes.length; li++) {
      var lAns = (rawLineParts[li] || '').trim().toUpperCase();
      var lLetter = (lAns.match(/[A-Z]/) || [])[0];
      if (!lLetter) continue;
      var lBox = lineBoxes[li];
      var lTarget = lBox.querySelector('li[data="' + lLetter + '"] a, li[data="' + lLetter + '"], a[data="' + lLetter + '"]');
      if (!lTarget) {
        var lItems = lBox.querySelectorAll('li a, li');
        for (var lii = 0; lii < lItems.length; lii++) {
          var lit = clean(lItems[lii].innerText).toUpperCase();
          if (lit === lLetter || lit.indexOf(lLetter + '.') === 0 || lit.indexOf(lLetter + ' ') === 0) {
            lTarget = lItems[lii];
            break;
          }
        }
      }
      if (lTarget) {
        try { lTarget.click(); lineMatched++; } catch (e) {}
      }
    }
    if (lineMatched > 0) {
      clickQuestionSaveButtons(el);
      return 1;
    }
  }
  var lineSelects = el.querySelectorAll('.thirdUlList .dept_select, .line_answer_ct select, select');
  if (lineSelects && lineSelects.length > 1) {
    var rawSelParts = ansStr.indexOf('|||') >= 0 ? ansStr.split('|||') : (ansStr.match(/[A-Z]/gi) || []);
    var selMatched = 0;
    for (var ls = 0; ls < lineSelects.length; ls++) {
      var sAns = (rawSelParts[ls] || '').trim().toUpperCase();
      var sLetter = (sAns.match(/[A-Z]/) || [])[0];
      if (!sLetter) continue;
      var sNode = lineSelects[ls];
      if (sNode.tagName === 'SELECT' && sNode.options) {
        for (var soi = 0; soi < sNode.options.length; soi++) {
          var optVal = (sNode.options[soi].value || '').toUpperCase();
          var optTxt = clean(sNode.options[soi].text).toUpperCase();
          if (optVal === sLetter || optTxt === sLetter || optTxt.indexOf(sLetter + '.') === 0) {
            sNode.selectedIndex = soi;
            sNode.dispatchEvent(new Event('change', { bubbles: true }));
            selMatched++;
            break;
          }
        }
      } else {
        var deptItem = sNode.querySelector('li[data="' + sLetter + '"] a, li[data="' + sLetter + '"], option[value="' + sLetter + '"]');
        if (deptItem) {
          try { deptItem.click(); selMatched++; } catch (e) {}
        }
      }
    }
    if (selMatched > 0) {
      clickQuestionSaveButtons(el);
      return 1;
    }
  }
  var elTextForType = clean(el.innerText);
  if (elTextForType.indexOf('选词填空') >= 0 || elTextForType.indexOf('拖拽到方框') >= 0) {
    var words = ansStr.indexOf('|||') >= 0 ? ansStr.split('|||') : ansStr.split(/#|｜|\|/);
    var dropZones = [];
    var rawBlanks = el.querySelectorAll('.fillBlank, .dragBlank, .wordBlank, .blank, .dropBox, .blankBox, [data-blank], [ondrop], .stem_blank, input[type="text"], [contenteditable="true"], span[class*="blank"], div[class*="blank"]');
    for (var bz = 0; bz < rawBlanks.length; bz++) {
      var bNode = rawBlanks[bz];
      if (bNode.closest && bNode.closest('.wordBox, .wordList, .selectWord')) continue;
      if (dropZones.indexOf(bNode) < 0) dropZones.push(bNode);
    }
    var chipPool = [];
    var rawChips = el.querySelectorAll('[draggable="true"], .wordItem, .dragItem, .optionWord, .word_item, .drag_item, .selectWord li, .selectWord span, .wordBox span, .wordBox div, .wordList li, .wordList span');
    for (var cp = 0; cp < rawChips.length; cp++) {
      var chNode = rawChips[cp];
      if (clean(chNode.innerText) && chipPool.indexOf(chNode) < 0) chipPool.push(chNode);
    }
    var wbWin = targetDoc.defaultView || window;
    var wbFilled = 0;
    for (var wi = 0; wi < dropZones.length && wi < words.length; wi++) {
      var targetWord = (words[wi] || '').trim();
      if (!targetWord) continue;
      var zone = dropZones[wi];
      if (zone.tagName === 'INPUT' || zone.tagName === 'TEXTAREA') {
        var wbProto = zone.tagName === 'TEXTAREA'
          ? (wbWin.HTMLTextAreaElement && wbWin.HTMLTextAreaElement.prototype)
          : (wbWin.HTMLInputElement && wbWin.HTMLInputElement.prototype);
        var wbDesc = wbProto && Object.getOwnPropertyDescriptor(wbProto, 'value');
        if (wbDesc && wbDesc.set) wbDesc.set.call(zone, targetWord);
        else zone.value = targetWord;
        zone.dispatchEvent(new Event('input', { bubbles: true }));
        zone.dispatchEvent(new Event('change', { bubbles: true }));
        zone.dispatchEvent(new Event('blur', { bubbles: true }));
        wbFilled++;
        continue;
      }
      var matchedChip = null;
      for (var mc = 0; mc < chipPool.length; mc++) {
        if (clean(chipPool[mc].innerText).toLowerCase() === targetWord.toLowerCase()) {
          matchedChip = chipPool[mc];
          break;
        }
      }
      if (!matchedChip) {
        for (var mc2 = 0; mc2 < chipPool.length; mc2++) {
          if (clean(chipPool[mc2].innerText).toLowerCase().indexOf(targetWord.toLowerCase()) >= 0) {
            matchedChip = chipPool[mc2];
            break;
          }
        }
      }
      if (matchedChip) {
        try {
          var dt = typeof DataTransfer === 'function' ? new DataTransfer() : null;
          if (dt) dt.setData('text/plain', targetWord);
          matchedChip.dispatchEvent(new DragEvent('dragstart', { bubbles: true, cancelable: true, dataTransfer: dt }));
          zone.dispatchEvent(new DragEvent('dragenter', { bubbles: true, cancelable: true, dataTransfer: dt }));
          zone.dispatchEvent(new DragEvent('dragover', { bubbles: true, cancelable: true, dataTransfer: dt }));
          zone.dispatchEvent(new DragEvent('drop', { bubbles: true, cancelable: true, dataTransfer: dt }));
          matchedChip.dispatchEvent(new DragEvent('dragend', { bubbles: true, cancelable: true, dataTransfer: dt }));
        } catch (e) {}
        if (clean(zone.innerText).toLowerCase().indexOf(targetWord.toLowerCase()) < 0) {
          try { matchedChip.click(); } catch (e) {}
          try { zone.click(); } catch (e) {}
        }
        wbFilled++;
      }
    }
    if (wbFilled > 0) {
      clickQuestionSaveButtons(el);
      return 1;
    }
  }
  var optEls = findOptionElements(el);
  if (optEls && optEls.length > 0) {
    var upper = ansStr.toUpperCase();
    var letters = upper.match(/[A-Z]/g) || [];
    var isTruthAns = /^(对|正确|是|√|✓|TRUE|T|YES|Y|1)$/i.test(ansStr);
    var isFalseAns = /^(错|错误|否|×|✗|FALSE|F|NO|N|0)$/i.test(ansStr);
    var matchedAny = false;
    var validIdx = 0;
    for (var j = 0; j < optEls.length; j++) {
      var opt = optEls[j];
      var txt = clean(opt.innerText);
      if (!txt && !opt.querySelector('img')) continue;
      var numEl = opt.querySelector('.num_option, .num_option_dx, span[class*="choice"][data], .option-letter');
      var numAttr = numEl && numEl.getAttribute('data');
      var numTxt = numEl ? clean(numEl.innerText) : '';
      var optLetter = numAttr || (numTxt.match(/^([A-Z])$/i) || [])[1] || opt.getAttribute('data') || (txt.match(/^([A-Z])[\s.、:：)]?/i) || [])[1] || String.fromCharCode(65 + validIdx);
      validIdx++;
      var strippedTxt = txt.replace(/^[A-Z]\s*[.、:：)）]?\s*/i, '').replace(/^\d+\s+/, '').trim();
      var dataVal = (numAttr || opt.getAttribute('data') || '').toLowerCase();
      var isMatch = false;
      if (isTruthAns) {
        if (/^(对|正确|是|√|✓|true)$/i.test(strippedTxt) || dataVal === 'true' || strippedTxt.indexOf('正确') >= 0 || strippedTxt === '对') isMatch = true;
      } else if (isFalseAns) {
        if (/^(错|错误|否|×|✗|false)$/i.test(strippedTxt) || dataVal === 'false' || strippedTxt.indexOf('错误') >= 0 || strippedTxt === '错') isMatch = true;
      } else if (optLetter && letters.indexOf(optLetter.toUpperCase()) >= 0) {
        isMatch = true;
      } else if (strippedTxt.length >= 2 && ansStr.indexOf(strippedTxt) >= 0) {
        isMatch = true;
      }
      if (isMatch) {
        var childInp = opt.querySelector('input[type="radio"], input[type="checkbox"]');
        if (!isOptionSelected(opt)) {
          try {
            if (childInp) childInp.click();
            else opt.click();
          } catch (e) {}
          if (!isOptionSelected(opt)) {
            var fallbackTarget = opt.querySelector('label, a, span.num_option, span.num_option_dx, span[onclick]');
            if (fallbackTarget) {
              try { fallbackTarget.click(); } catch (e) {}
            }
          }
          if (childInp && !childInp.checked) {
            childInp.checked = true;
            try {
              childInp.dispatchEvent(new Event('input', { bubbles: true }));
              childInp.dispatchEvent(new Event('change', { bubbles: true }));
            } catch (e) {}
          }
        }
        matchedAny = true;
      }
    }
    if (matchedAny) return 1;
  }
  var selEl = el.querySelector('select');
  if (selEl && selEl.options) {
    var selUpper = ansStr.toUpperCase();
    var selLetter = (selUpper.match(/[A-Z]/) || [])[0];
    var validSelIdx = 0;
    for (var si = 0; si < selEl.options.length; si++) {
      var sOpt = selEl.options[si];
      var sTxt = clean(sOpt.text);
      if (!sTxt || sTxt.indexOf('请选择') >= 0) continue;
      var curLetter = String.fromCharCode(65 + validSelIdx);
      validSelIdx++;
      if ((selLetter && curLetter === selLetter) || (sTxt.length >= 2 && ansStr.indexOf(sTxt) >= 0)) {
        selEl.selectedIndex = si;
        selEl.dispatchEvent(new Event('change', { bubbles: true }));
        return 1;
      }
    }
  }
  var allInputs = el.querySelectorAll('textarea, input[type="text"], input[type="number"]');
  var inputs = [];
  for (var ii = 0; ii < allInputs.length; ii++) {
    var cand = allInputs[ii];
    if (cand.closest && cand.closest('.edui-toolbar, .search, .searchBox')) continue;
    inputs.push(cand);
  }
  var parts = ansStr.indexOf('|||') >= 0 ? ansStr.split('|||') : ansStr.split(/#|｜|\|/);
  var inputFilled = false;
  var win = targetDoc.defaultView || window;
  var qidAttr = el.getAttribute('data') || (el.id || '').replace(/\D+/g, '');
  var ueHandledIds = {};
  for (var m = 0; m < inputs.length; m++) {
    var ta = inputs[m];
    var val = (inputs.length > 1 && parts[m] !== undefined) ? parts[m].trim() : ansStr;
    var proto = ta.tagName === 'TEXTAREA'
      ? (win.HTMLTextAreaElement && win.HTMLTextAreaElement.prototype)
      : (win.HTMLInputElement && win.HTMLInputElement.prototype);
    var desc = proto && Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) desc.set.call(ta, val);
    else ta.value = val;
    ta.dispatchEvent(new Event('input', { bubbles: true }));
    ta.dispatchEvent(new Event('change', { bubbles: true }));
    ta.dispatchEvent(new Event('keyup', { bubbles: true }));
    ta.dispatchEvent(new Event('blur', { bubbles: true }));
    try {
      if (win.jQuery) win.jQuery(ta).trigger('input').trigger('change');
    } catch (e) {}
    if (ta.id && win.UE && typeof win.UE.getEditor === 'function') {
      try {
        var ed = win.UE.getEditor(ta.id);
        if (ed && typeof ed.setContent === 'function') {
          var edHtml = '<p>' + val.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/\n/g, '<br/>') + '</p>';
          ed.setContent(edHtml);
          if (typeof ed.sync === 'function') ed.sync();
          if (typeof ed.fireEvent === 'function') {
            ed.fireEvent('contentChange');
            ed.fireEvent('blur');
          }
          ueHandledIds[ta.id] = true;
        }
      } catch (e) {}
    }
    inputFilled = true;
  }
  if (qidAttr && win.UE && win.UE.instants) {
    try {
      var ueIdx = 0;
      for (var uk in win.UE.instants) {
        var inst = win.UE.instants[uk];
        var taId = inst && inst.textarea ? (inst.textarea.id || '') : '';
        if ((taId && taId.indexOf(qidAttr) >= 0) || (uk && String(uk).indexOf(qidAttr) >= 0)) {
          if (!taId || !ueHandledIds[taId]) {
            var uVal = (parts.length > 1 && parts[ueIdx] !== undefined) ? parts[ueIdx].trim() : ansStr;
            if (typeof inst.setContent === 'function') {
              inst.setContent('<p>' + uVal.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/\n/g, '<br/>') + '</p>');
              if (typeof inst.sync === 'function') inst.sync();
              if (typeof inst.fireEvent === 'function') {
                inst.fireEvent('contentChange');
                inst.fireEvent('blur');
              }
              inputFilled = true;
            }
          }
          ueIdx++;
        }
      }
    } catch (e) {}
  }
  var innerFrames = el.querySelectorAll('iframe');
  for (var f = 0; f < innerFrames.length; f++) {
    try {
      var fDoc = innerFrames[f].contentDocument;
      if (fDoc && fDoc.body) {
        var fVal = (innerFrames.length > 1 && parts[f] !== undefined) ? parts[f].trim() : ansStr;
        var htmlVal = '<p>' + fVal.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/\n/g, '<br/>') + '</p>';
        fDoc.body.innerHTML = htmlVal;
        fDoc.body.dispatchEvent(new Event('input', { bubbles: true }));
        fDoc.body.dispatchEvent(new Event('blur', { bubbles: true }));
        inputFilled = true;
      }
    } catch (e) {}
  }
  if (inputFilled) {
    clickQuestionSaveButtons(el);
  }
  return inputFilled ? 1 : 0;
})();
"""
}

private const val JS_TRIGGER_SAVE = """
(function() {
  var docs = [document];
  try {
    var frames = document.querySelectorAll('iframe');
    for (var i = 0; i < frames.length; i++) {
      try { if (frames[i].contentDocument) docs.push(frames[i].contentDocument); } catch (e) {}
    }
  } catch (e) {}
  for (var d = 0; d < docs.length; d++) {
    var doc = docs[d];
    var btn = doc.querySelector('.saveWork, #saveWork, a[onclick*="saveWork"], button[onclick*="saveWork"]');
    if (btn) { btn.click(); return true; }
    var links = doc.querySelectorAll('a, button');
    for (var j = 0; j < links.length; j++) {
      var t = (links[j].innerText || '').trim();
      if (t === '暂时保存' || t === '暂存' || t === '保存') {
        links[j].click();
        return true;
      }
    }
  }
  return false;
})();
"""

private const val JS_TRIGGER_SUBMIT = """
(function() {
  var docs = [document];
  try {
    var frames = document.querySelectorAll('iframe');
    for (var i = 0; i < frames.length; i++) {
      try { if (frames[i].contentDocument) docs.push(frames[i].contentDocument); } catch (e) {}
    }
  } catch (e) {}
  for (var d = 0; d < docs.length; d++) {
    var doc = docs[d];
    var btn = doc.querySelector('.btnSubmit, #submitWork, .submitWork, .submitBtn, .submit-btn, .btn_submit, button[type="submit"], a[onclick*="btnBlueSubmit"], a[onclick*="submitWork"], button[onclick*="submit"], .noticeDetail_editContainer .addReply, .replyEdit .addReply');
    if (btn) { btn.click(); return true; }
    var links = doc.querySelectorAll('a, button');
    for (var j = 0; j < links.length; j++) {
      var t = (links[j].innerText || '').trim();
      if (t === '提交' || t === '提交作业' || t === '提交问卷' || t === '交卷' || t === '提交试卷') {
        links[j].click();
        return true;
      }
    }
  }
  return false;
})();
"""

private const val JS_CONFIRM_SUBMIT_POPUP = """
(function() {
  var docs = [document];
  try {
    var frames = document.querySelectorAll('iframe');
    for (var i = 0; i < frames.length; i++) {
      try { if (frames[i].contentDocument) docs.push(frames[i].contentDocument); } catch (e) {}
    }
  } catch (e) {}
  for (var d = 0; d < docs.length; d++) {
    var doc = docs[d];
    var okBtn = doc.querySelector('.popDiv .bluebtn, .maskDiv .bluebtn, .confirm, .okBtn, a[onclick*="submitWork"]');
    if (okBtn) { okBtn.click(); return true; }
    var links = doc.querySelectorAll('.popDiv a, .popDiv button, .maskDiv a, .maskDiv button, .ui-dialog button');
    for (var j = 0; j < links.length; j++) {
      var t = (links[j].innerText || '').trim();
      if (t === '确定' || t === '确认' || t === '提交' || t === '交卷') {
        links[j].click();
        return true;
      }
    }
  }
  return false;
})();
"""

private const val JS_TRY_OPEN_EXAM_FULL_PREVIEW = """
(function() {
  var href = (window.location && window.location.href) ? window.location.href : '';
  if (href.indexOf('ispreview=1') >= 0 || href.indexOf('examPreview') >= 0 || href.indexOf('topreview') >= 0) {
    return 'already_full';
  }
  var docs = [document];
  try {
    var frames = document.querySelectorAll('iframe');
    for (var i = 0; i < frames.length; i++) {
      try { if (frames[i].contentDocument) docs.push(frames[i].contentDocument); } catch (e) {}
    }
  } catch (e) {}
  var visibleLeafCount = 0;
  for (var d = 0; d < docs.length; d++) {
    var raw = docs[d].querySelectorAll('.questionLi, .TiMu');
    for (var i = 0; i < raw.length; i++) {
      var el = raw[i];
      if (el.querySelector('.questionLi, .TiMu')) continue;
      if ((el.innerText || '').trim().length > 0 && el.offsetHeight > 0) {
        visibleLeafCount++;
      }
    }
  }
  if (visibleLeafCount > 1) {
    return 'already_full';
  }
  function triggerClick(el) {
    if (!el) return false;
    if (el.getAttribute && el.getAttribute('target') === '_blank') {
      el.removeAttribute('target');
    }
    el.click();
    return true;
  }
  function cleanTxt(el) {
    return (el.innerText || el.textContent || '').replace(/\s+/g, '').trim();
  }
  function isPreviewText(txt) {
    return txt === '整卷预览' || txt === '预览整卷' || txt === '显示全部题目' || txt === '全部题目' ||
      (txt.indexOf('整卷预览') >= 0 && txt.length <= 10);
  }
  for (var d = 0; d < docs.length; d++) {
    var doc = docs[d];
    var actionEls = doc.querySelectorAll('a, button, input[type="button"]');
    for (var j = 0; j < actionEls.length; j++) {
      var c = actionEls[j];
      if (c.offsetParent === null) continue;
      var onclickStr = (c.getAttribute('onclick') || '') + ' ' + (c.getAttribute('href') || '');
      var txt = cleanTxt(c) || (c.value || '').replace(/\s+/g, '').trim();
      if (/topreview|examPreview|previewPaper|preview/i.test(onclickStr) && (txt.indexOf('整卷') >= 0 || txt.indexOf('预览') >= 0)) {
        if (triggerClick(c)) return 'clicked';
      }
    }
    for (var j = 0; j < actionEls.length; j++) {
      var c = actionEls[j];
      if (c.offsetParent === null) continue;
      var txt = cleanTxt(c) || (c.value || '').replace(/\s+/g, '').trim();
      if (isPreviewText(txt)) {
        if (triggerClick(c)) return 'clicked';
      }
    }
  }
  for (var d = 0; d < docs.length; d++) {
    var doc = docs[d];
    var containers = doc.querySelectorAll('span, li, div');
    for (var j = 0; j < containers.length; j++) {
      var c = containers[j];
      if (c.offsetParent === null) continue;
      var txt = cleanTxt(c);
      if (!isPreviewText(txt)) continue;
      var hasChildMatch = false;
      var children = c.children || [];
      for (var ch = 0; ch < children.length; ch++) {
        var cTxt = cleanTxt(children[ch]);
        if (cTxt.indexOf('整卷预览') >= 0 || cTxt.indexOf('全部题目') >= 0 || cTxt.indexOf('预览整卷') >= 0) {
          hasChildMatch = true;
          break;
        }
      }
      if (hasChildMatch) continue;
      var target = c.querySelector('a, button') || (c.closest ? c.closest('[onclick], a, button') : null) || c;
      if (triggerClick(target)) return 'clicked';
    }
  }
  try {
    if (typeof topreview === 'function') {
      topreview();
      return 'clicked';
    }
  } catch (e) {}
  return 'not_found';
})();
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun StudyWebViewScreen(
    title: String,
    url: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val snackbarHostState = LocalSnackbarHostState.current
    val coroutineScope = rememberCoroutineScope()
    val iosColors = LocalIosColors.current
    val client = StudyHttpClient.instance

    var loadProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var filePathCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var hasAutoOpenedTarget by remember(url) { mutableStateOf(false) }
    var hasAutoClickedExamPreview by remember(url) { mutableStateOf(false) }

    var isAiConfigDialogVisible by remember { mutableStateOf(false) }
    var isAiProgressDialogVisible by remember { mutableStateOf(false) }
    var isAiRunning by remember { mutableStateOf(false) }
    var isConfirmSubmitDialogVisible by remember { mutableStateOf(false) }
    val aiLogs = remember { mutableStateListOf<String>() }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        filePathCallback?.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
        filePathCallback = null
    }

    suspend fun evaluateJs(script: String): String = suspendCancellableCoroutine { cont ->
        val view = webViewRef
        if (view == null) {
            cont.resume("")
            return@suspendCancellableCoroutine
        }
        view.evaluateJavascript(script) { value ->
            if (cont.isActive) {
                cont.resume(value ?: "")
            }
        }
    }

    var aiSearchResultsByQuestion by remember {
        mutableStateOf<Map<Int, List<AiSearchResultItem>>>(emptyMap())
    }
    var inspectingSearchQuestionIndex by remember { mutableStateOf<Int?>(null) }
    var currentPageUrl by remember(url) { mutableStateOf(url) }
    var cachedAnswerEntry by remember(url) {
        mutableStateOf(StudyAiHelper.findTemporaryAnswerCache(context, url))
    }
    var pendingCachedConfirmEntry by remember { mutableStateOf<CachedAiAnswerEntry?>(null) }

    suspend fun fillAnswersToPage(
        answers: List<AnsweredQuestion>,
        isFromCache: Boolean
    ) {
        if (isFromCache) {
            val previewAction = evaluateJs(JS_TRY_OPEN_EXAM_FULL_PREVIEW).trim('"')
            if (previewAction == "clicked") {
                hasAutoClickedExamPreview = true
                aiLogs.add("检测到单题考试模式，正在自动切换「整卷预览」...")
                for (attempt in 0 until 16) {
                    delay(500L)
                    val probeJsonLiteral = evaluateJs(JS_EXTRACT_QUESTIONS)
                    val probeUnwrapped = runCatching {
                        JSON.parseObject("{\"v\":$probeJsonLiteral}").getString("v")
                    }.getOrDefault("[]") ?: "[]"
                    val probeArray = runCatching { JSON.parseArray(probeUnwrapped) }.getOrNull()
                    if (probeArray != null && probeArray.size > 1) {
                        break
                    }
                }
            }
        }
        val progressLineIndex = aiLogs.size
        aiLogs.add("正在写入第 0/${answers.size} 题...")
        var filledCount = 0
        answers.forEachIndexed { idx, ans ->
            aiLogs[progressLineIndex] = "正在写入第 ${idx + 1}/${answers.size} 题..."
            val singleRes = evaluateJs(buildFillSingleAnswerJs(ans))
            if (singleRes == "1") {
                filledCount++
            }
            if (idx < answers.lastIndex) {
                delay(Random.nextLong(500L, 950L))
            }
        }
        aiLogs[progressLineIndex] = "已逐题填入 $filledCount/${answers.size} 道题。"
        val savedRaw = evaluateJs(JS_TRIGGER_SAVE)
        if (savedRaw == "true") {
            aiLogs.add("已完成暂存，请核对后手动点击「提交」。")
        } else {
            aiLogs.add("答案已写入页面，请核对后手动保存或提交。")
        }
    }

    fun refillFromCache(entry: CachedAiAnswerEntry) {
        if (isAiRunning) return
        isAiRunning = true
        aiLogs.clear()
        aiSearchResultsByQuestion = entry.searchResultsByQuestion
        inspectingSearchQuestionIndex = null
        val ageMinutes = ((System.currentTimeMillis() - entry.cachedAtMillis) / 60_000L).coerceAtLeast(0L)
        aiLogs.add("正在使用临时缓存重填（${ageMinutes}分钟前生成，共 ${entry.answers.size} 题）...")
        isAiProgressDialogVisible = true
        coroutineScope.launch {
            runCatching {
                fillAnswersToPage(entry.answers, isFromCache = true)
            }.onFailure { throwable ->
                if (throwable is CancellationException) throw throwable
                aiLogs.add("重填失败: ${throwable.message ?: "未知错误"}")
            }
            isAiRunning = false
        }
    }

    fun startAiAnswering(isForceRequery: Boolean = false) {
        val config = StudyAiHelper.loadConfig(context)
        val currentPuid = StudyHttpClient.instance?.puid ?: 0
        if (config.channelMode == AiChannelMode.BYOK && config.apiKey.isBlank()) {
            snackbarHostState.displaySnackbar("请先配置 AI 接口 Key", coroutineScope)
            isAiConfigDialogVisible = true
            return
        }
        if (config.channelMode == AiChannelMode.CLOUD && currentPuid <= 0) {
            snackbarHostState.displaySnackbar("请先登录学习通账号后再使用云端通道", coroutineScope)
            return
        }
        if (isAiRunning) return
        isAiRunning = true
        aiLogs.clear()
        aiSearchResultsByQuestion = emptyMap()
        inspectingSearchQuestionIndex = null
        aiLogs.add("正在扫描当前页面题目...")
        isAiProgressDialogVisible = true

        coroutineScope.launch {
            runCatching {
                val previewAction = evaluateJs(JS_TRY_OPEN_EXAM_FULL_PREVIEW).trim('"')
                if (previewAction == "clicked") {
                    hasAutoClickedExamPreview = true
                    aiLogs.add("检测到单题考试模式，正在自动切换「整卷预览」...")
                    for (attempt in 0 until 16) {
                        delay(500L)
                        val probeJsonLiteral = evaluateJs(JS_EXTRACT_QUESTIONS)
                        val probeUnwrapped = runCatching {
                            JSON.parseObject("{\"v\":$probeJsonLiteral}").getString("v")
                        }.getOrDefault("[]") ?: "[]"
                        val probeArray = runCatching { JSON.parseArray(probeUnwrapped) }.getOrNull()
                        if (probeArray != null && probeArray.size > 1) {
                            break
                        }
                    }
                }
                val rawJsonLiteral = evaluateJs(JS_EXTRACT_QUESTIONS)
                val unwrapped = runCatching {
                    JSON.parseObject("{\"v\":$rawJsonLiteral}").getString("v")
                }.getOrDefault("[]") ?: "[]"
                val parsedArray = JSON.parseArray(unwrapped)
                val questions = buildList {
                    if (parsedArray != null) {
                        for (i in parsedArray.indices) {
                            val obj = parsedArray.getJSONObject(i) ?: continue
                            val opts = obj.getJSONArray("options")?.mapNotNull { it?.toString() } ?: emptyList()
                            val imgs = obj.getJSONArray("images")?.mapNotNull { it?.toString() } ?: emptyList()
                            add(
                                ExtractedQuestion(
                                    index = obj.getIntValue("index"),
                                    type = obj.getString("type") ?: "简答",
                                    stem = obj.getString("stem") ?: "",
                                    options = opts,
                                    images = imgs
                                )
                            )
                        }
                    }
                }
                if (questions.isEmpty()) {
                    aiLogs.add("未识别到可作答题目，请先进入具体的答题页面后再试。")
                    return@runCatching
                }
                val activeUrl = webViewRef?.url ?: currentPageUrl
                if (!isForceRequery) {
                    val matchedCache = StudyAiHelper.findTemporaryAnswerCache(context, activeUrl, questions)
                    if (matchedCache != null) {
                        cachedAnswerEntry = matchedCache
                        isAiProgressDialogVisible = false
                        pendingCachedConfirmEntry = matchedCache
                        return@runCatching
                    }
                }
                if (config.channelMode == AiChannelMode.CLOUD) {
                    val pricing = StudyAiHelper.fetchCloudStatus(context, config, currentPuid)
                        .getOrNull()?.pricing ?: CloudPricingInfo()
                    val totalImages = if (config.isVisionEnabled) questions.sumOf { it.images.size } else 0
                    val estLi = StudyAiHelper.estimateBatchCostLi(
                        questionCount = questions.size,
                        imageCount = totalImages,
                        isOfficialSearch = config.searchMode == AiSearchMode.DEEPSEEK_OFFICIAL,
                        pricing = pricing
                    )
                    aiLogs.add("云端通道预估本次花费约 ${StudyAiHelper.formatYuanFromLi(estLi)}（后付费）")
                }
                val statusLineIndex = aiLogs.size
                aiLogs.add(
                    if (config.channelMode == AiChannelMode.CLOUD) {
                        "已识别 ${questions.size} 道题目，正在请求云端 DeepSeek..."
                    } else {
                        "已识别 ${questions.size} 道题目，正在调用 ${config.model}..."
                    }
                )
                val batchResult = StudyAiHelper.answerQuestions(
                    context = context,
                    config = config,
                    questions = questions,
                    puid = currentPuid
                ) { statusMsg ->
                    coroutineScope.launch {
                        aiLogs[statusLineIndex] = statusMsg
                    }
                }
                StudyAiHelper.saveTemporaryAnswerCache(context, activeUrl, questions, batchResult)
                cachedAnswerEntry = StudyAiHelper.findTemporaryAnswerCache(context, activeUrl, questions)
                aiSearchResultsByQuestion = batchResult.searchResultsByQuestion
                val answers = batchResult.answers
                aiLogs[statusLineIndex] = "已完成检索与推理，AI 返回 ${answers.size} 题答案，正在逐题写入页面..."
                batchResult.usage?.let { usage ->
                    if (config.channelMode == AiChannelMode.CLOUD) {
                        aiLogs.add(
                            "本次消耗 ${usage.totalTokens} tokens（含 ${usage.imageCount} 图）+ ${usage.searchCount} 次官方搜索，预估 ${StudyAiHelper.formatYuanFromLi(usage.costLi)}"
                        )
                    } else if (usage.totalTokens > 0) {
                        aiLogs.add(
                            "本次消耗 ${usage.totalTokens} tokens（含 ${usage.imageCount} 图）+ ${usage.searchCount} 次官方搜索"
                        )
                    }
                }
                fillAnswersToPage(answers, isFromCache = false)
            }.onFailure { throwable ->
                if (throwable is CancellationException) throw throwable
                aiLogs.add("答题失败: ${throwable.message ?: "未知错误"}")
            }
            isAiRunning = false
        }
    }

    pendingCachedConfirmEntry?.let { entry ->
        val ageMinutes = ((System.currentTimeMillis() - entry.cachedAtMillis) / 60_000L).coerceAtLeast(0L)
        StudyAlertDialog(
            onDismissRequest = { pendingCachedConfirmEntry = null },
            title = {
                Text(
                    "检测到临时答题缓存",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    "本页已有 ${ageMinutes} 分钟前生成的临时答案（${entry.answers.size} 题，6 小时内有效）。是否直接重填，避免重复请求 AI 消耗资源？",
                    fontSize = 14.sp,
                    color = iosColors.label
                )
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                    pendingCachedConfirmEntry = null
                    startAiAnswering(isForceRequery = true)
                }) {
                    Text("重新作答")
                }
            },
            confirmButton = {
                Button(onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                    pendingCachedConfirmEntry = null
                    refillFromCache(entry)
                }) {
                    Text("直接重填")
                }
            }
        )
    }

    if (isAiConfigDialogVisible) {
        AiConfigDialog(onDismissRequest = { isAiConfigDialogVisible = false })
    }

    if (isConfirmSubmitDialogVisible) {
        StudyAlertDialog(
            onDismissRequest = { isConfirmSubmitDialogVisible = false },
            title = {
                Text(
                    "确认提交",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Text(
                    "确定要提交当前作业或考试吗？提交后通常无法再修改答案。",
                    fontSize = 14.sp,
                    color = iosColors.label
                )
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                    isConfirmSubmitDialogVisible = false
                }) {
                    Text("取消")
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = iosColors.green,
                        contentColor = Color.White
                    ),
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        isConfirmSubmitDialogVisible = false
                        coroutineScope.launch {
                            val submitted = evaluateJs(JS_TRIGGER_SUBMIT)
                            if (submitted == "true") {
                                delay(450L)
                                evaluateJs(JS_CONFIRM_SUBMIT_POPUP)
                                snackbarHostState.displaySnackbar("已触发提交并确认", coroutineScope)
                            } else {
                                snackbarHostState.displaySnackbar("当前页面未找到提交按钮", coroutineScope)
                            }
                        }
                    }
                ) {
                    Text("确认提交")
                }
            }
        )
    }

    if (isAiProgressDialogVisible) {
        StudyAlertDialog(
            onDismissRequest = {
                if (!isAiRunning) isAiProgressDialogVisible = false
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isAiRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = iosColors.primary
                        )
                    }
                    Text(
                        if (isAiRunning) "AI 正在作答" else "AI 作答完成",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    aiLogs.forEach { logLine ->
                        Text(
                            text = "• $logLine",
                            fontSize = 13.sp,
                            color = iosColors.label
                        )
                    }
                    if (aiSearchResultsByQuestion.isNotEmpty()) {
                        Text(
                            text = "联网搜索结果（点击查看）：",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = iosColors.secondaryLabel,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            aiSearchResultsByQuestion.entries
                                .filter { it.value.isNotEmpty() }
                                .sortedBy { it.key }
                                .forEach { (qIdx, items) ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(iosColors.tertiaryFill)
                                            .clickable {
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                                inspectingSearchQuestionIndex = qIdx
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "第 ${qIdx + 1} 题 · ${items.size}条",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = iosColors.primary
                                        )
                                    }
                                }
                        }
                    }
                }
            },
            dismissButton = {
                val entry = cachedAnswerEntry
                if (!isAiRunning && entry != null) {
                    OutlinedButton(onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        refillFromCache(entry)
                    }) {
                        Text("重新填入")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isAiRunning,
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        isAiProgressDialogVisible = false
                    }
                ) {
                    Text(if (isAiRunning) "执行中..." else "完成")
                }
            }
        )
    }

    inspectingSearchQuestionIndex?.let { qIdx ->
        val items = aiSearchResultsByQuestion[qIdx].orEmpty()
        SearchResultsBottomSheet(
            questionDisplayIndex = qIdx + 1,
            items = items,
            onDismissRequest = { inspectingSearchQuestionIndex = null }
        )
    }

    BackHandler {
        val currentWebView = webViewRef
        if (currentWebView != null && currentWebView.canGoBack()) {
            currentWebView.goBack()
        } else {
            onBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(iosColors.background)
    ) {
        IosNavigationBar(
            title = title,
            onBack = {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                onBack()
            },
            actions = {
                IconButton(onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                    webViewRef?.reload()
                }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh_rounded),
                        contentDescription = "刷新",
                        tint = iosColors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_link),
                        contentDescription = "浏览器打开",
                        tint = iosColors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        )

        if (isLoading && loadProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadProgress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = iosColors.primary,
                trackColor = iosColors.tertiaryFill
            )
        }

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { ctx ->
                if (client != null) {
                    StudyTaskHelper.syncCookiesToWebView(client)
                }
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.WHITE)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    settings.userAgentString =
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val target = request?.url?.toString() ?: return false
                            return if (target.startsWith("http://") || target.startsWith("https://")) {
                                false
                            } else {
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                                }
                                true
                            }
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            isLoading = true
                        }

                        override fun onPageFinished(view: WebView?, pageUrl: String?) {
                            isLoading = false
                            val density = ctx.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
                            val viewWidthDp = ((view?.width?.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels) / density)
                                .toInt()
                                .coerceIn(320, 1200)
                            val currentUrl = pageUrl ?: url
                            currentPageUrl = currentUrl
                            cachedAnswerEntry = StudyAiHelper.findTemporaryAnswerCache(context, currentUrl)
                            val isQuizOrQuestionnaireUrl = currentUrl.contains("/page/quiz/", ignoreCase = true) ||
                                currentUrl.contains("questionnaire", ignoreCase = true) ||
                                currentUrl.contains("wenjuan", ignoreCase = true) ||
                                currentUrl.contains("pcpick/stu", ignoreCase = true)
                            val isExamUrl = currentUrl.contains("/exam-ans/", ignoreCase = true) ||
                                currentUrl.contains("/exam/", ignoreCase = true) ||
                                currentUrl.contains("examnotes", ignoreCase = true) ||
                                currentUrl.contains("examId=", ignoreCase = true) ||
                                currentUrl.contains("reVersionTest", ignoreCase = true) ||
                                currentUrl.contains("reVersionPaper", ignoreCase = true)
                            val fixViewportAndLayoutJs = """
                                (function(){
                                  window.open=function(u){if(u){window.top.location.href=u;}return null;};
                                  var isExamPage=$isExamUrl;
                                  var isQuizOrQuestionnairePage=$isQuizOrQuestionnaireUrl;
                                  var hasQuestionOrListLayout=!!document.querySelector('.questionLi,.TiMu,.question-item,.option-list,.wenjuan_item,.wj_item,.questionnaire,.mainContent,.mark_table,.mark_item,.marking_content,.topicDetail,#bbsTopicDetail,.quiz-wrap,.rightBox,.leftBox,.ulDiv,.bottomList,.fanyaMarking,.fanyaMarking_left,.fanyaMarking_right,.marking_main,.examNotes,.exam_main,.topicNumber,.mark_title,.exam-box,.paper_content,iframe');
                                  var bodyText=(document.body&&(document.body.innerText||'')||'').replace(/\s+/g,' ').trim();
                                  var isSubmitResultPage=!isExamPage&&!isQuizOrQuestionnairePage&&!hasQuestionOrListLayout&&bodyText.length>0&&bodyText.length<300&&/(提交时间|查看详情|修改答案|提交成功|已完成|分)/.test(bodyText);
                                  var measuredWidth=Math.max((document.documentElement&&document.documentElement.scrollWidth)||0,(document.body&&document.body.scrollWidth)||0);
                                  var wideNodes=document.querySelectorAll('body > div,.main,.fanyaMarking,.marking_main,.examNotes,.exam_main,.header,.subNav,.fanyaMarking_right,.rightBox,.leftBox');
                                  for(var k=0;k<wideNodes.length;k++){
                                    var wn=wideNodes[k];
                                    var ow=wn.offsetWidth||0;
                                    var wr=wn.getBoundingClientRect?wn.getBoundingClientRect():null;
                                    var rightEdge=wr?(wr.right+(window.scrollX||0)):0;
                                    var cand=Math.max(ow,Math.ceil(rightEdge));
                                    if(cand>measuredWidth&&cand<=2200){measuredWidth=cand;}
                                  }
                                  var hasWidePcLayout=!isSubmitResultPage&&(isExamPage||isQuizOrQuestionnairePage||hasQuestionOrListLayout||measuredWidth>800);
                                  var sw=$viewWidthDp;
                                  var c='width=device-width, initial-scale=1.0, minimum-scale=0.25, maximum-scale=3.0, user-scalable=yes';
                                  if(hasWidePcLayout){
                                    var w=Math.max(measuredWidth,1200);
                                    var sc=Math.min(1,sw/w);
                                    c='width='+w+', initial-scale='+sc.toFixed(3)+', minimum-scale=0.1, maximum-scale=3.0, user-scalable=yes';
                                  }
                                  var vms=document.querySelectorAll('meta[name="viewport"]');
                                  for(var vi=1;vi<vms.length;vi++){vms[vi].parentNode&&vms[vi].parentNode.removeChild(vms[vi]);}
                                  var m=vms[0];
                                  if(m){m.setAttribute('content',c);}else{m=document.createElement('meta');m.name='viewport';m.content=c;document.head&&document.head.appendChild(m);}
                                  if(document.head){
                                    var st=document.getElementById('agy_layout_fix_style');
                                    if(!st){st=document.createElement('style');st.id='agy_layout_fix_style';document.head.appendChild(st);}
                                    if(isSubmitResultPage){
                                      st.textContent='html,body{min-height:100% !important;min-width:0 !important;width:100% !important;max-width:100vw !important;overflow-x:hidden !important;overflow-y:auto !important;background:#f5f7fa !important;margin:0 !important;}body > div, .header, .subNav{max-width:100vw !important;min-width:0 !important;box-sizing:border-box !important;}';
                                    }else{
                                      st.textContent='html,body{min-height:100% !important;overflow-x:auto !important;overflow-y:auto !important;}';
                                    }
                                  }
                                  var nodes=document.querySelectorAll('body > div,[style*="position"],.main,.box,.content,.subPageMain,.popDiv,.maskDiv');
                                  for(var i=0;i<nodes.length;i++){
                                    var el=nodes[i];
                                    var r=el.getBoundingClientRect?el.getBoundingClientRect():null;
                                    if(!r)continue;
                                    var cs=window.getComputedStyle?window.getComputedStyle(el):null;
                                    if(!cs)continue;
                                    var mt=parseFloat(cs.marginTop||'0');
                                    var ml=parseFloat(cs.marginLeft||'0');
                                    if(isSubmitResultPage){
                                      if((cs.position==='fixed'||cs.position==='absolute')&&r.height>80&&r.width<window.innerWidth*1.2){
                                        el.style.setProperty('left','50%','important');
                                        el.style.setProperty('right','auto','important');
                                        el.style.setProperty('top','88px','important');
                                        el.style.setProperty('margin-left','0px','important');
                                        el.style.setProperty('margin-top','0px','important');
                                        el.style.setProperty('transform','translateX(-50%)','important');
                                        el.style.setProperty('width','calc(100vw - 40px)','important');
                                        el.style.setProperty('max-width','420px','important');
                                        el.style.setProperty('box-sizing','border-box','important');
                                      }
                                      continue;
                                    }
                                    if(r.height<=60||r.bottom<=20||r.top>=0)continue;
                                    if(cs.position==='fixed'||cs.position==='absolute'||(cs.transform&&cs.transform!=='none')||mt<0){
                                      el.style.setProperty('top','48px','important');
                                      el.style.setProperty('margin-top','0px','important');
                                      if(cs.left==='50%'||ml<0||(cs.transform&&cs.transform!=='none')){
                                        el.style.setProperty('left','50%','important');
                                        el.style.setProperty('margin-left','0px','important');
                                        el.style.setProperty('transform','translateX(-50%)','important');
                                      }else{
                                        el.style.setProperty('transform','none','important');
                                      }
                                    }
                                  }
                                  window.scrollTo(0,0);
                                })();
                            """.trimIndent()
                            view?.evaluateJavascript(fixViewportAndLayoutJs, null)
                            view?.postDelayed({
                                view.evaluateJavascript(fixViewportAndLayoutJs, null)
                            }, 350L)
                            view?.postDelayed({
                                view.evaluateJavascript(fixViewportAndLayoutJs, null)
                            }, 1000L)
                            val isExamAnswerPage = (currentUrl.contains("/exam-ans/exam/test/", ignoreCase = true) ||
                                currentUrl.contains("reVersionTest", ignoreCase = true)) &&
                                !currentUrl.contains("examnotes", ignoreCase = true)
                            if (!hasAutoClickedExamPreview && isExamAnswerPage) {
                                view?.postDelayed({
                                    view.evaluateJavascript(JS_TRY_OPEN_EXAM_FULL_PREVIEW) { res ->
                                        if (res?.trim('"') == "clicked") {
                                            hasAutoClickedExamPreview = true
                                        }
                                    }
                                }, 400L)
                            }
                            if (!hasAutoOpenedTarget && (pageUrl?.contains("stucoursemiddle") == true || pageUrl?.contains("mycourse/stu") == true || pageUrl?.contains("studentcourse") == true || pageUrl?.contains("/work/list") == true || pageUrl?.contains("/work/stu-work") == true || pageUrl?.contains("pcpick/stu") == true)) {
                                val escapedTitle = JSON.toJSONString(title)
                                val targetActiveId = url.substringAfter("#active_", "").takeIf { it.all { ch -> ch.isDigit() } && it.isNotEmpty() }.orEmpty()
                                val escapedActiveId = JSON.toJSONString(targetActiveId)
                                val autoOpenJs = """
                                    (function(){
                                      var targetActiveId = $escapedActiveId;
                                      var targetTitle = ($escapedTitle || '').replace(/^\[问卷\]\s*/, '').replace(/\s+/g, ' ').trim();
                                      function tryOpen(doc) {
                                        if (!doc) return false;
                                        if (targetActiveId) {
                                          var byId = doc.querySelector('[onclick*="activeDetail(' + targetActiveId + '"]') || doc.querySelector('[onclick*="' + targetActiveId + '"]');
                                          if (byId) {
                                            byId.click();
                                            return true;
                                          }
                                        }
                                        var items = doc.querySelectorAll('li[data], .bottomList ul li, ul li, .Mct[onclick], [onclick*="activeDetail"], [onclick*="goTask"]');
                                        for (var i = 0; i < items.length; i++) {
                                          var txt = (items[i].innerText || '').replace(/\s+/g, ' ').trim();
                                          if (txt && txt.indexOf(targetTitle) >= 0) {
                                            var dataUrl = items[i].getAttribute('data');
                                            if (dataUrl && (dataUrl.indexOf('work') >= 0 || dataUrl.indexOf('http') === 0)) {
                                              window.top.location.href = dataUrl;
                                              return true;
                                            }
                                            var innerTarget = items[i].querySelector('a, p.overHidden2, .overHidden2, dd');
                                            if (innerTarget) innerTarget.click();
                                            items[i].click();
                                            return true;
                                          }
                                        }
                                        return false;
                                      }
                                      if (tryOpen(document)) return true;
                                      var frames = document.querySelectorAll('iframe');
                                      for (var f = 0; f < frames.length; f++) {
                                        var fDoc = null;
                                        try { fDoc = frames[f].contentDocument; } catch(e) {}
                                        if (fDoc) {
                                          if (tryOpen(fDoc)) return true;
                                        } else {
                                          var fSrc = frames[f].getAttribute('src') || '';
                                          if (fSrc.indexOf('work') >= 0) {
                                            window.top.location.href = fSrc;
                                            return false;
                                          }
                                        }
                                      }
                                      return false;
                                    })();
                                """.trimIndent()
                                val pollDelays = longArrayOf(500L, 1200L, 2200L, 3500L)
                                pollDelays.forEach { waitMs ->
                                    view?.postDelayed({
                                        if (!hasAutoOpenedTarget) {
                                            view.evaluateJavascript(autoOpenJs) { clicked ->
                                                if (clicked == "true") {
                                                    hasAutoOpenedTarget = true
                                                }
                                            }
                                        }
                                    }, waitMs)
                                }
                            }
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            loadProgress = newProgress
                        }

                        override fun onShowFileChooser(
                            webView: WebView?,
                            filePathCallbackParam: ValueCallback<Array<Uri>>?,
                            fileChooserParams: FileChooserParams?
                        ): Boolean {
                            filePathCallback?.onReceiveValue(null)
                            filePathCallback = filePathCallbackParam
                            filePickerLauncher.launch(arrayOf("*/*"))
                            return true
                        }
                    }

                    webViewRef = this
                    loadUrl(url)
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(iosColors.tabBar)
                .navigationBarsPadding()
        ) {
            HorizontalDivider(thickness = 0.5.dp, color = iosColors.separator)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        coroutineScope.launch {
                            val saved = evaluateJs(JS_TRIGGER_SAVE)
                            snackbarHostState.displaySnackbar(
                                if (saved == "true") "已触发暂存" else "当前页面未找到暂存按钮",
                                coroutineScope
                            )
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("暂存", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        isAiConfigDialogVisible = true
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("设置", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
                cachedAnswerEntry?.let { entry ->
                    OutlinedButton(
                        onClick = {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                            refillFromCache(entry)
                        },
                        enabled = !isAiRunning,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("重填", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
                Button(
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        startAiAnswering()
                    },
                    enabled = !isAiRunning,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = iosColors.primary,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sparkles),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        "AI 答题",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Button(
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        isConfirmSubmitDialogVisible = true
                    },
                    enabled = !isAiRunning,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = iosColors.green,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        "提交",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

private fun cleanSearchDisplayText(raw: String): String {
    return raw
        .replace(Regex("""```[\s\S]*?```"""), " ")
        .replace(Regex("""^\s{0,3}#{1,6}\s+""", RegexOption.MULTILINE), "")
        .replace(Regex("""^\s*[-*•]\s+""", RegexOption.MULTILINE), "")
        .replace("**", "")
        .replace("__", "")
        .replace("`", "")
        .replace(Regex("""\n{3,}"""), "\n\n")
        .trim()
}

private fun extractDisplayHost(rawUrl: String): String {
    if (rawUrl.isBlank()) return ""
    return runCatching {
        rawUrl.toUri().host.orEmpty().removePrefix("www.")
    }.getOrDefault("")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchResultsBottomSheet(
    questionDisplayIndex: Int,
    items: List<AiSearchResultItem>,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val iosColors = LocalIosColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = iosColors.card,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "第 $questionDisplayIndex 题 · 联网参考",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = iosColors.label
                    )
                    Text(
                        text = "共 ${items.size} 条来源，点击卡片可展开全文",
                        fontSize = 12.sp,
                        color = iosColors.secondaryLabel
                    )
                }
                TextButton(onClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onDismissRequest()
                }) {
                    Text("关闭", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(items) { idx, item ->
                    var isExpanded by remember(idx, item.url) { mutableStateOf(false) }
                    val cleanedSnippet = remember(item.snippet) {
                        cleanSearchDisplayText(item.snippet)
                    }
                    val cleanedTitle = remember(item.title, cleanedSnippet, item.url) {
                        val t = cleanSearchDisplayText(item.title)
                        if (t.isNotBlank() && t != "无标题") {
                            t
                        } else if (cleanedSnippet.isNotBlank()) {
                            cleanedSnippet.lineSequence().firstOrNull { it.isNotBlank() }?.take(28).orEmpty()
                        } else {
                            extractDisplayHost(item.url).ifBlank { "网页参考 ${idx + 1}" }
                        }
                    }
                    val hostLabel = remember(item.url) { extractDisplayHost(item.url) }
                    val isDeepSeek = item.source.contains("DeepSeek", ignoreCase = true)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(iosColors.tertiaryFill)
                            .animateContentSize()
                            .clickable {
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                isExpanded = !isExpanded
                            }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(iosColors.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = iosColors.primary
                                )
                            }
                            Text(
                                text = cleanedTitle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = iosColors.label,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IosBadge(
                                text = item.source,
                                color = if (isDeepSeek) iosColors.primary else iosColors.tealAccent
                            )
                        }

                        if (cleanedSnippet.isNotBlank()) {
                            Text(
                                text = cleanedSnippet,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = iosColors.secondaryLabel,
                                maxLines = if (isExpanded) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = buildString {
                                    if (hostLabel.isNotBlank()) append(hostLabel)
                                    if (cleanedSnippet.length > 70) {
                                        if (isNotEmpty()) append(" · ")
                                        append(if (isExpanded) "收起" else "展开全文")
                                    }
                                },
                                fontSize = 11.sp,
                                color = iosColors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (item.url.startsWith("http")) {
                                Text(
                                    text = "打开原文 ↗",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = iosColors.primary,
                                    modifier = Modifier.clickable {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, item.url.toUri())
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

