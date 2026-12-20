package app.tvapps

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 30.0: окно «Свой язык»: код и название, автоперевод по сети, файл для перевода и загрузка готового файла. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LangDialog(onClose: () -> Unit) {
    val t = LocalBaseTh.current ?: LocalTh.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf(LangPack.pref(ctx, "code", LangPack.saved(ctx).let { LangPack.code })) }
    var name by remember { mutableStateOf(LangPack.pref(ctx, "name", LangPack.name)) }
    var engine by remember { mutableStateOf(LangPack.pref(ctx, "engine", LangTranslate.MYMEMORY)) }
    var key by remember { mutableStateOf(LangPack.pref(ctx, "key_$engine")) }
    var url by remember { mutableStateOf(LangPack.pref(ctx, "url_${LangTranslate.LIBRE}", "https://libretranslate.com")) }
    var ask by remember { mutableStateOf("") }
    var have by remember { mutableStateOf(LangPack.count()) }
    val allCount = remember { LangPack.english(ctx).size }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    fun cleanCode() = code.trim().lowercase().replace('_', '-')

    val saveFile = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { to ->
        if (to != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    LangPack.setPref(ctx, "code", cleanCode()); LangPack.setPref(ctx, "name", name.trim())
                    ctx.contentResolver.openOutputStream(to, "wt")!!.use { it.write(LangPack.exportJson(ctx, cleanCode(), name.trim()).toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            toast(if (ok) ctx.getString(R.string.lc_saved) else ctx.getString(R.string.lc_bad_file))
        }
    }
    val openFile = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { from ->
        if (from != null) scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val text = ctx.contentResolver.openInputStream(from)!!.use { it.readBytes() }.toString(Charsets.UTF_8)
                    val imp = LangPack.parse(ctx, text)
                    val merged = HashMap(LangPack.saved(ctx)); merged.putAll(imp.strings)
                    val c = if (imp.code != "xx") imp.code else cleanCode().ifBlank { "xx" }
                    val n = imp.name.ifBlank { name.trim() }
                    LangPack.save(ctx, c, n, merged)
                    Triple(imp, c, n)
                }.getOrNull()
            }
            if (r == null) toast(ctx.getString(R.string.lc_bad_file))
            else {
                code = r.second; name = r.third; have = LangPack.count()
                toast(ctx.getString(R.string.lc_imported, r.first.strings.size, r.first.skipped))
            }
        }
    }

    fun start() {
        val c = cleanCode()
        if (c.isBlank()) { toast(ctx.getString(R.string.lc_need_code)); return }
        if ((engine == LangTranslate.DEEPL || engine == LangTranslate.GOOGLE) && key.isBlank()) { toast(ctx.getString(R.string.lc_need_key)); return }
        if (engine == LangTranslate.LIBRE && url.isBlank()) { toast(ctx.getString(R.string.lc_need_url)); return }
        LangPack.setPref(ctx, "code", c); LangPack.setPref(ctx, "name", name.trim()); LangPack.setPref(ctx, "engine", engine)
        LangPack.setPref(ctx, "key_$engine", key.trim()); LangPack.setPref(ctx, "url_${LangTranslate.LIBRE}", url.trim())
        LangTranslate.start(ctx, c, name.trim().ifBlank { c }, engine)
    }

    // после окончания автоперевода обновляем счётчик
    val busy = LangTranslate.running
    androidx.compose.runtime.LaunchedEffect(busy, LangTranslate.done) { have = LangPack.count() }
    // автоперевод закончился целиком: язык включается сам, файл не нужен
    var sawBusy by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(busy) {
        if (busy) sawBusy = true
        else if (sawBusy && LangTranslate.result == "ok" && LangPack.count() > 0 && Cfg.lang != LangPack.CUSTOM) {
            Cfg.changeLang(LangPack.CUSTOM); onClose(); (ctx as? android.app.Activity)?.recreate()
        }
    }

    if (ask == "code") TextDialog(stringResource(R.string.lc_code), code, onDone = { code = it; LangPack.setPref(ctx, "code", cleanCode()); ask = "" }, onClose = { ask = "" })
    if (ask == "name") TextDialog(stringResource(R.string.lc_name), name, onDone = { name = it; LangPack.setPref(ctx, "name", it.trim()); ask = "" }, onClose = { ask = "" })
    if (ask == "key") TextDialog(stringResource(R.string.lc_key), key, stringResource(R.string.lc_key_h), onDone = { key = it.trim(); LangPack.setPref(ctx, "key_$engine", key); ask = "" }, onClose = { ask = "" }, secret = true)
    if (ask == "url") TextDialog(stringResource(R.string.lc_url), url, onDone = { url = it.trim(); ask = "" }, onClose = { ask = "" })

    val maxH = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    MotionDialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MouseDragInDialog()
        FixedFont { androidx.compose.runtime.CompositionLocalProvider(LocalTh provides t) {
            Column(
                dlgWidth(320.dp, 560.dp).heightIn(max = maxH).clip(RoundedCornerShape(20.dp)).background(t.bg)
                    .border(1.dp, t.border, RoundedCornerShape(20.dp)).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.lc_title), color = t.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.lc_hint), color = t.hint, fontSize = 12.sp)
                ActionRow(HIcons.input, stringResource(R.string.lc_code), cleanCode().ifBlank { "-" }) { ask = "code" }
                ActionRow(HIcons.list, stringResource(R.string.lc_name), name.ifBlank { "-" }) { ask = "name" }
                Text(stringResource(R.string.lc_have, have, allCount), color = t.sub, fontSize = 13.sp)

                Text(stringResource(R.string.lc_auto), color = t.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                Text(stringResource(R.string.lc_auto_h), color = t.hint, fontSize = 12.sp)
                Text(stringResource(R.string.lc_engine), color = t.sub, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        LangTranslate.MYMEMORY to R.string.lc_eng_mm, LangTranslate.LIBRE to R.string.lc_eng_libre,
                        LangTranslate.DEEPL to R.string.lc_eng_deepl, LangTranslate.GOOGLE to R.string.lc_eng_google,
                    ).forEach { (id, res) ->
                        Chip(stringResource(res), engine == id) { engine = id; key = LangPack.pref(ctx, "key_$id") }
                    }
                }
                if (engine == LangTranslate.LIBRE) ActionRow(HIcons.wifi, stringResource(R.string.lc_url), url) { ask = "url" }
                if (engine != LangTranslate.MYMEMORY) ActionRow(HIcons.gear, stringResource(R.string.lc_key), if (key.isBlank()) "-" else "••••••••") { ask = "key" }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (busy) Chip(stringResource(R.string.lc_stop), false) { LangTranslate.stop() }
                    else Chip(stringResource(R.string.lc_start), true) { start() }
                }
                if (busy) Text(stringResource(R.string.lc_progress, LangTranslate.done, LangTranslate.total), color = t.accent, fontSize = 13.sp)
                else {
                    val r = LangTranslate.result
                    val msg = when {
                        r == "ok" -> stringResource(R.string.lc_done, have)
                        r == "limit" -> stringResource(R.string.lc_limit)
                        r.startsWith("err:") -> stringResource(R.string.lc_err, r.removePrefix("err:"))
                        else -> ""
                    }
                    if (msg.isNotEmpty()) Text(msg, color = t.sub, fontSize = 13.sp)
                }

                Text(stringResource(R.string.lc_manual), color = t.sub, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                ActionRow(HIcons.save, stringResource(R.string.lc_export), stringResource(R.string.lc_export_h)) {
                    saveFile.launch("appmenu-lang-${cleanCode().ifBlank { "xx" }}.json")
                }
                ActionRow(HIcons.download, stringResource(R.string.lc_import), stringResource(R.string.lc_import_h)) {
                    openFile.launch(arrayOf("*/*"))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Chip(stringResource(R.string.lc_use), true) {
                        if (LangPack.count() == 0) toast(ctx.getString(R.string.lc_have, 0, allCount))
                        else {
                            Cfg.changeLang(LangPack.CUSTOM)
                            onClose()
                            (ctx as? android.app.Activity)?.recreate()
                        }
                    }
                    Chip(stringResource(R.string.lc_remove), false) {
                        LangTranslate.stop()
                        LangPack.clear(ctx); have = 0
                        if (Cfg.lang == LangPack.CUSTOM) { Cfg.changeLang(""); onClose(); (ctx as? android.app.Activity)?.recreate() }
                    }
                    Chip(stringResource(R.string.cancel), false) { onClose() }
                }
            }
        } }
    }
}
