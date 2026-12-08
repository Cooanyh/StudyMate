package xin.coren.studymate.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import xin.coren.studymate.R
import xin.coren.studymate.data.model.StudyTaskEntity
import xin.coren.studymate.data.model.StudyTaskType

class StudyMateWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return StudyMateRemoteViewsFactory(applicationContext)
    }
}

private class StudyMateRemoteViewsFactory(
    private val context: Context
) : RemoteViewsService.RemoteViewsFactory {
    private var tasks: List<StudyTaskEntity> = emptyList()

    override fun onCreate() {
        tasks = StudyMateWidgetProvider.loadPendingTasksSync(context)
    }

    override fun onDataSetChanged() {
        tasks = StudyMateWidgetProvider.loadPendingTasksSync(context)
    }

    override fun onDestroy() {
        tasks = emptyList()
    }

    override fun getCount(): Int = tasks.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_studymate_item)
        val task = tasks.getOrNull(position) ?: return views
        val typeLabel = when (task.type) {
            StudyTaskType.HOMEWORK -> "作业"
            StudyTaskType.QUIZ -> "随堂"
            StudyTaskType.DISCUSSION -> "讨论"
            StudyTaskType.EXAM -> "考试"
        }
        views.setTextViewText(R.id.widget_item_title, "[$typeLabel] ${task.title}")
        val meta = buildString {
            append(task.courseName)
            if (task.deadlineText.isNotBlank()) {
                append(" · ")
                append(task.deadlineText)
            }
        }
        views.setTextViewText(R.id.widget_item_meta, meta)
        val fillInIntent = Intent().apply {
            putExtra(StudyMateWidgetProvider.EXTRA_WIDGET_ACTION, StudyMateWidgetProvider.ACTION_OPEN_STUDY)
        }
        views.setOnClickFillInIntent(R.id.widget_item_root, fillInIntent)
        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = true
}
