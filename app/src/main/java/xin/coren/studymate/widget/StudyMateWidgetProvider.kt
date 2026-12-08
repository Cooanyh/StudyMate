package xin.coren.studymate.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import xin.coren.studymate.MainActivity
import xin.coren.studymate.R
import xin.coren.studymate.core.HiddenCourseManager
import xin.coren.studymate.data.auth.StudyHttpClient
import xin.coren.studymate.data.auth.StudySessionStore
import xin.coren.studymate.data.model.StudyOverviewSnapshot
import xin.coren.studymate.data.model.StudyTaskEntity
import xin.coren.studymate.data.model.StudyTaskStatus
import xin.coren.studymate.data.study.StudyTaskHelper
import java.io.File

class StudyMateWidgetProvider : AppWidgetProvider() {
    companion object {
        const val EXTRA_WIDGET_ACTION = "studymate_widget_action"
        const val ACTION_OPEN_STUDY = "open_study"
        const val ACTION_OPEN_RANDOM_QUIZ = "open_random_quiz"

        fun refreshAction(context: Context): String = "${context.packageName}.widget.REFRESH"

        fun requestUpdateAll(context: Context) {
            val appContext = context.applicationContext
            val appWidgetManager = AppWidgetManager.getInstance(appContext)
            val componentName = ComponentName(appContext, StudyMateWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
            if (appWidgetIds.isEmpty()) return
            CoroutineScope(Dispatchers.IO).launch {
                runCatching {
                    HiddenCourseManager.init(appContext)
                    val snapshot = loadActiveSnapshot(appContext)
                    val pendingTasks = resolvePendingTasks(snapshot)
                    appWidgetIds.forEach { appWidgetId ->
                        val views = buildRemoteViews(appContext, appWidgetId, pendingTasks.size)
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    }
                    appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_tasks_list)
                }
            }
        }

        fun loadPendingTasksSync(context: Context): List<StudyTaskEntity> = runBlocking {
            val appContext = context.applicationContext
            HiddenCourseManager.init(appContext)
            val snapshot = loadActiveSnapshot(appContext)
            resolvePendingTasks(snapshot)
        }

        private fun loadActiveSnapshot(context: Context): StudyOverviewSnapshot? {
            val puid = StudySessionStore.getActiveSession(context)?.puid ?: 0
            if (puid > 0) {
                StudyTaskHelper.loadSnapshot(context, puid)?.let { return it }
            }
            val latestFile = context.filesDir
                .listFiles { file ->
                    file.name.startsWith("study_overview_") && file.name.endsWith(".json")
                }
                ?.maxByOrNull { it.lastModified() }
                ?: return null
            val fallbackPuid = latestFile.name
                .removePrefix("study_overview_")
                .removeSuffix(".json")
                .toIntOrNull()
                ?: return null
            return StudyTaskHelper.loadSnapshot(context, fallbackPuid)
        }

        private fun resolvePendingTasks(snapshot: StudyOverviewSnapshot?): List<StudyTaskEntity> {
            if (snapshot == null) return emptyList()
            val hiddenConfig = HiddenCourseManager.configFlow.value
            val pending = snapshot.tasks
                .filter { it.status == StudyTaskStatus.PENDING }
                .filterNot { HiddenCourseManager.isStudyTaskHidden(it.courseId, it.classId, hiddenConfig) }
            return StudyTaskHelper.sortTasksByDeadline(pending)
        }

        private fun buildRemoteViews(
            context: Context,
            appWidgetId: Int,
            pendingCount: Int
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_studymate)
            views.setTextViewText(R.id.widget_pending_badge, "${pendingCount} 项待办")

            val serviceIntent = Intent(context, StudyMateWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_tasks_list, serviceIntent)
            views.setEmptyView(R.id.widget_tasks_list, R.id.widget_empty_text)

            val itemTemplateIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, ACTION_OPEN_STUDY)
            }
            val itemTemplatePending = PendingIntent.getActivity(
                context,
                1001,
                itemTemplateIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_tasks_list, itemTemplatePending)

            val refreshIntent = Intent(context, StudyMateWidgetProvider::class.java).apply {
                action = refreshAction(context)
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                1002,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)

            val studyIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, ACTION_OPEN_STUDY)
            }
            val studyPending = PendingIntent.getActivity(
                context,
                1003,
                studyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_study_home, studyPending)

            val quizIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WIDGET_ACTION, ACTION_OPEN_RANDOM_QUIZ)
            }
            val quizPending = PendingIntent.getActivity(
                context,
                1004,
                quizIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_random_quiz, quizPending)

            return views
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        requestUpdateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == refreshAction(context)) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                val res = runCatching {
                    val appContext = context.applicationContext
                    HiddenCourseManager.init(appContext)
                    val client = StudyHttpClient.instance ?: StudyHttpClient.loadFromStore(appContext)
                    if (client != null) {
                        StudyTaskHelper.startGlobalRefresh(appContext, client, isManual = true)
                    }
                    requestUpdateAll(appContext)
                }
                val err = res.exceptionOrNull()
                if (err is CancellationException) throw err
                pendingResult.finish()
            }
        }
    }
}
