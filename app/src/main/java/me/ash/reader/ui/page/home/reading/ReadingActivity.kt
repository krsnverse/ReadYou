package me.ash.reader.ui.page.home.reading

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import org.json.JSONObject

private fun Context.activityLog(account: Int) =
    getSharedPreferences("reading_activity_v1_$account", Context.MODE_PRIVATE)

// A separate record from the RSS read flag. Sample only while a page is visible and focused.
@Composable
internal fun TrackReading(account: Int, id: String, feedId: String, publication: String, title: String,
    html: String, list: LazyListState, scroll: ScrollState, starred: Boolean) {
    val view = LocalView.current
    val prefs = remember(account) { view.context.activityLog(account) }
    val savePlace by rememberUpdatedState(starred)
    LaunchedEffect(account,id,html,list,scroll) {
        val length = withContext(Dispatchers.Default) { org.jsoup.Jsoup.parseBodyFragment(html).text().length }
        if (length < 150) return@LaunchedEffect
        val key = "entry:$id" // Account-scoped, keeping repeat visits idempotent.
        val entry = JSONObject(prefs.getString(key,"{}") ?: "{}")
        var elapsed = entry.optInt("seconds")
        var coverage = entry.optInt("coverage")
        var previous = -1f
        var idle = 0
        var pending = 0
        var day = LocalDate.now().toString()
        fun flush() {
            if (pending == 0) return
            val edit = prefs.edit()
            edit.putInt("time:$day",prefs.getInt("time:$day",0)+pending)
            pending = 0
            entry.put("seconds",elapsed).put("coverage",coverage)
            if (savePlace) {
                entry.put("index",list.firstVisibleItemIndex).put("offset",list.firstVisibleItemScrollOffset)
                    .put("web",scroll.value).put("length",length)
            }
            edit.putString(key,entry.toString()).apply()
        }
        if (savePlace && entry.optInt("length")==length && list.firstVisibleItemIndex==0 && scroll.value==0) {
            withFrameNanos { }
            if (entry.optInt("index") in 0 until list.layoutInfo.totalItemsCount)
                list.scrollToItem(entry.optInt("index"),entry.optInt("offset"))
            if (entry.optInt("web")>0) scroll.scrollTo(entry.optInt("web"))
        }
        try {
            while (true) {
                delay(1000)
                if (!view.hasWindowFocus() || !view.isShown || view.windowVisibility != android.view.View.VISIBLE) {
                    flush()
                    continue
                }
                val info = list.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()
                val progress = if (last != null && info.totalItemsCount > 2) {
                    val fraction = ((info.viewportEndOffset-last.offset).toFloat()/last.size.coerceAtLeast(1)).coerceIn(0f,1f)
                    ((last.index-1+fraction)/(info.totalItemsCount-2)).coerceIn(0f,1f)
                } else if (scroll.maxValue in 1 until Int.MAX_VALUE) {
                    (scroll.value + view.height.toFloat())/(scroll.maxValue + view.height.toFloat())
                } else continue
                // Only credit intervals actually seen on screen. A jump to the footer
                // leaves holes in the coverage mask, even when the user waits there.
                val top = if (last != null && info.totalItemsCount > 2) {
                    val first = info.visibleItemsInfo.first()
                    val offset = (-first.offset).coerceAtLeast(0).toFloat()/first.size.coerceAtLeast(1)
                    ((first.index-1+offset)/(info.totalItemsCount-2)).coerceIn(0f,1f)
                } else scroll.value.toFloat()/(scroll.maxValue + view.height.toFloat())
                if (progress != previous) idle=0 else idle++
                val jumped = previous>=0 && kotlin.math.abs(progress-previous)>.35f
                previous=progress
                if (idle>=45 || jumped || progress<=top || list.isScrollInProgress || scroll.isScrollInProgress) continue
                val today=LocalDate.now().toString()
                if (today!=day) { flush(); day=today }
                elapsed++
                pending++
                for (bin in 0..9) {
                    val center = (bin+.5f)/10f
                    if (center in top..progress) coverage = coverage or (1 shl bin)
                }
                val enough = elapsed >= (length/42).coerceAtLeast(10)
                if (!entry.has("day") && progress>=.90f && enough &&
                    Integer.bitCount(coverage)>=7) {
                    entry.put("feedId",feedId).put("day",day).put("title",title).put("publisher",publication)
                    flush()
                } else if (pending>=15) flush()
            }
        } finally { flush() }
    }
}

private data class Finished(val date: LocalDate,val publisher:String,val title:String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivitySheet(account:Int, names:Map<String,String> = emptyMap(), dismiss:()->Unit) {
    val context=LocalContext.current
    val prefs=remember(account){context.activityLog(account)}
    val entries by produceState<List<Finished>>(emptyList(),account,names) {
        value=withContext(Dispatchers.Default) {
            prefs.all.mapNotNull { (key,v) ->
                if (!key.startsWith("entry:") || v !is String) return@mapNotNull null
                val item=JSONObject(v)
                if (!item.has("day")) null else Finished(LocalDate.parse(item.getString("day")),
                    names[item.optString("feedId")] ?: item.optString("publisher"),item.optString("title"))
            }
        }
    }
    val today=LocalDate.now()
    var monthly by remember { mutableStateOf(false) }
    var back by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<LocalDate?>(null) }
    var goal by remember { mutableIntStateOf(prefs.getInt("goal",0)) }
    var editing by remember { mutableStateOf(false) }
    val start=if(monthly) today.withDayOfMonth(1).minusMonths(back.toLong())
        else today.minusDays((today.dayOfWeek.value-1).toLong()+7L*back)
    val count=if(monthly) start.lengthOfMonth() else 7
    val days=List(count){start.plusDays(it.toLong())}
    val prev=if(monthly) start.minusMonths(1) else start.minusWeeks(1)
    val period=entries.filter{it.date in days}
    val prior=entries.count{it.date>=prev && it.date<start}
    val top=period.groupingBy{it.publisher}.eachCount().maxByOrNull{it.value}
    val active=days.sumOf{prefs.getInt("time:$it",0)}
    val dates=entries.map{it.date}.toSet()
    var cursor=if(today in dates) today else today.minusDays(1)
    var streak=0
    while(cursor in dates){streak++; cursor=cursor.minusDays(1)}
    val weekCompleted = entries.count { it.date in today.minusDays(today.dayOfWeek.value-1L)..today }
    val colors=MaterialTheme.colorScheme
    val fmt=DateTimeFormatter.ofPattern("d MMM")
    fun shift(amount:Int){back=(back+amount).coerceAtLeast(0);selected=null}
    ModalBottomSheet(onDismissRequest=dismiss,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=24.dp)
            .pointerInput(monthly,back) {
                var distance=0f
                detectHorizontalDragGestures(onDragStart={distance=0f},onDragEnd={
                    if(kotlin.math.abs(distance)>56.dp.toPx()) shift(if(distance>0) 1 else -1)
                }) { _,dx -> distance+=dx }
            },verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("Reading activity",style=MaterialTheme.typography.headlineSmall)
            Surface(shape=MaterialTheme.shapes.large,color=colors.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Weekly goal",style=MaterialTheme.typography.titleMedium)
                            Text(if(goal==0) "$weekCompleted articles this week" else "$weekCompleted / $goal articles",style=MaterialTheme.typography.bodyMedium)
                        }
                        TextButton(onClick={editing=true}) { Text(if(goal==0) "Set goal" else "Edit") }
                    }
                    if(goal>0) LinearProgressIndicator(
                        progress={ (weekCompleted.toFloat()/goal).coerceIn(0f,1f) },
                        modifier=Modifier.fillMaxWidth()
                    )
                }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(!monthly,{monthly=false;shift(-back)},{Text("Week")})
                FilterChip(monthly,{monthly=true;shift(-back)},{Text("Month")})
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={shift(1)}){Text("Earlier")}
                Text(if(monthly) start.format(DateTimeFormatter.ofPattern("MMM yyyy")) else start.format(fmt)+" – "+days.last().format(fmt))
                TextButton(onClick={shift(-1)},enabled=back>0){Text("Later")}
            }
            Surface(shape=MaterialTheme.shapes.large,color=colors.surfaceContainerHigh){
                Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Text("${period.size} completed",style=MaterialTheme.typography.headlineMedium)
                    Text("${active/60} min active  ·  $prior completed last ${if(monthly) "month" else "week"}")
                    Text("Current streak  ·  $streak days")
                    if(top!=null) Text("Most read  ·  ${top.key} (${top.value})")
                }
            }
            Text("Activity calendar", style=MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                listOf("Mon","Tue","Wed","Thu","Fri","Sat","Sun").forEach { label ->
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                        Text(label,style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                    }
                }
            }
            val cells=List<LocalDate?>(start.dayOfWeek.value-1){null}+days
            for(row in cells.chunked(7)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    repeat(7){i->
                        val day=row.getOrNull(i)
                        val n=period.count{it.date==day}
                        val tint=when {
                            day==null -> androidx.compose.ui.graphics.Color.Transparent
                            day==selected -> colors.primary
                            day>today -> colors.surfaceContainer
                            n==0 -> colors.surfaceContainerHigh
                            n==1 -> colors.primary.copy(alpha=.20f)
                            n<=3 -> colors.primary.copy(alpha=.42f)
                            else -> colors.primary
                        }
                        Box(Modifier.weight(1f).height(36.dp).background(tint,RoundedCornerShape(6.dp))
                            .clickable(enabled=day!=null && day<=today){selected=day},contentAlignment=Alignment.Center){
                            if(day!=null) Text(day.dayOfMonth.toString(),style=MaterialTheme.typography.labelMedium,
                                color=if(day==selected || n>=4) colors.onPrimary else if(day>today) colors.onSurfaceVariant.copy(alpha=.5f) else colors.onSurface)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                Text("Less",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                listOf(colors.surfaceContainerHigh,colors.primary.copy(alpha=.20f),colors.primary.copy(alpha=.42f),colors.primary).forEach { tint ->
                    Box(Modifier.padding(end=4.dp).size(13.dp).background(tint,RoundedCornerShape(3.dp)))
                }
                Text("More",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
            }
            selected?.let { date ->
                Text(date.format(fmt)+"  ·  "+prefs.getInt("time:$date",0)/60+" min")
                period.filter{it.date==date}.forEach { Text(it.title,style=MaterialTheme.typography.bodyMedium) }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
    if(editing) {
        var draft by remember { mutableFloatStateOf(goal.toFloat()) }
        AlertDialog(onDismissRequest={editing=false},title={Text("Weekly goal")},text={
            Column{
                Text(if(draft.toInt()==0) "Off" else "${draft.toInt()} articles")
                Slider(value=draft,onValueChange={draft=it},valueRange=0f..70f,steps=69)
            }
        },confirmButton={TextButton(onClick={goal=draft.toInt();prefs.edit().putInt("goal",goal).apply();editing=false}){Text("Save")}},
            dismissButton={TextButton(onClick={editing=false}){Text("Cancel")}})
    }
}
