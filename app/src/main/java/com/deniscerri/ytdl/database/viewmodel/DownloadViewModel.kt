package com.deniscerri.ytdl.database.viewmodel

import android.app.Application
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Parcelable
import android.util.DisplayMetrics
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.preference.PreferenceManager
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.deniscerri.ytdl.App
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.core.RuntimeManager
import com.deniscerri.ytdl.database.DBManager
import com.deniscerri.ytdl.database.dao.DownloadDao
import com.deniscerri.ytdl.database.enums.DownloadType
import com.deniscerri.ytdl.database.models.CommandTemplate
import com.deniscerri.ytdl.database.models.DownloadItem
import com.deniscerri.ytdl.database.models.DownloadItemConfigureMultiple
import com.deniscerri.ytdl.database.models.DownloadItemSimple
import com.deniscerri.ytdl.database.models.Format
import com.deniscerri.ytdl.database.models.HistoryItem
import com.deniscerri.ytdl.database.models.ResultItem
import com.deniscerri.ytdl.database.repository.DownloadRepository
import com.deniscerri.ytdl.database.repository.HistoryRepository
import com.deniscerri.ytdl.database.repository.ResultRepository
import com.deniscerri.ytdl.ui.downloadcard.MultipleItemFormatTuple
import com.deniscerri.ytdl.util.LocaleUtil
import com.deniscerri.ytdl.util.Extensions.needsDataUpdating
import com.deniscerri.ytdl.util.Extensions.toListString
import com.deniscerri.ytdl.util.afterFormatRefresh
import com.deniscerri.ytdl.util.NotificationUtil
import com.deniscerri.ytdl.util.extractors.ytdlp.YTDLPUtil
import com.deniscerri.ytdl.util.AlarmScheduler
import com.deniscerri.ytdl.util.DownloadQueueUtil
import com.deniscerri.ytdl.work.background.UpdateMultipleDownloadsDataWorker
import com.deniscerri.ytdl.work.background.UpdateMultipleDownloadsFormatsWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize


@OptIn(ExperimentalCoroutinesApi::class)
class DownloadViewModel(private val application: Application) : AndroidViewModel(application) {
    private val dbManager: DBManager
    val repository : DownloadRepository
    private val sharedPreferences: SharedPreferences
    private val itemFactory: DownloadItemFactory
    private val notificationUtil = NotificationUtil(application)
    private val ytdlpUtil: YTDLPUtil
    private val resources : Resources

    val allDownloads : Flow<PagingData<DownloadItem>>
    // filters the queue list, set from the search field in the queue sheet
    val queuedSearchQuery = MutableStateFlow("")
    val queuedDownloads : Flow<PagingData<DownloadItemSimple>>
    val activeDownloads : Flow<List<DownloadItem>>
    val activePausedDownloads : Flow<List<DownloadItem>>
    val cancelledDownloads : Flow<PagingData<DownloadItemSimple>>
    val erroredDownloads : Flow<PagingData<DownloadItemSimple>>
    val savedDownloads : Flow<PagingData<DownloadItemSimple>>
    val scheduledDownloads : Flow<PagingData<DownloadItemSimple>>

    val activeDownloadsCount : Flow<Int>
    val activePausedDownloadsCount : Flow<Int>
    val queuedDownloadsCount : Flow<Int>
    val queuedPausedDownloadsCount : Flow<Int>
    val pausedDownloadsCount : Flow<Int>
    val cancelledDownloadsCount : Flow<Int>
    val erroredDownloadsCount : Flow<Int>
    val savedDownloadsCount : Flow<Int>
    val scheduledDownloadsCount : Flow<Int>
    val pausedAllDownloads = MediatorLiveData(PausedAllDownloadsState.HIDDEN)
    private val pausedAllDownloadsFlow : Flow<PausedAllDownloadsState>
    private var isPausingResuming = false
    enum class PausedAllDownloadsState {
        PAUSE, RESUME, PROCESSING, HIDDEN
    }

    @Parcelize
    data class AlreadyExistsIDs(
        var downloadItemID: Long,
        var historyItemID : Long?
    ) : Parcelable

    val alreadyExistsUiState: MutableStateFlow<List<AlreadyExistsIDs>> = MutableStateFlow(
        mutableListOf()
    )

    private val dao: DownloadDao
    private val historyRepository: HistoryRepository
    private val resultRepository: ResultRepository

    var processingItems = MutableStateFlow(false)
    var processingItemsJob : Job? = null
    var processingSort = MutableStateFlow("ASC")

    init {
        dbManager =  DBManager.getInstance(application)
        dao = dbManager.downloadDao
        val commandTemplateDao = dbManager.commandTemplateDao
        repository = DownloadRepository(dao)
        historyRepository = HistoryRepository(dbManager.historyDao)
        resultRepository = ResultRepository(dbManager.resultDao, commandTemplateDao, application)
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(application)
        ytdlpUtil = YTDLPUtil(application, commandTemplateDao)
        val confTmp = Configuration(application.resources.configuration)
        confTmp.setLocale(LocaleUtil.currentLocale())
        val metrics = DisplayMetrics()
        resources = Resources(application.assets, metrics, confTmp)
        itemFactory = DownloadItemFactory(
            application, sharedPreferences, commandTemplateDao, resources, resultRepository.YTDLNIS_SEARCH
        )

        activeDownloadsCount = repository.activeDownloadsCount
        activePausedDownloadsCount = repository.activePausedDownloadsCount
        queuedDownloadsCount = repository.queuedDownloadsCount
        queuedPausedDownloadsCount = repository.queuedPausedDownloadsCount
        pausedDownloadsCount = repository.pausedDownloadsCount
        cancelledDownloadsCount = repository.cancelledDownloadsCount
        erroredDownloadsCount = repository.erroredDownloadsCount
        savedDownloadsCount = repository.savedDownloadsCount
        scheduledDownloadsCount = repository.scheduledDownloadsCount

        allDownloads = repository.allDownloads.flow
        queuedDownloads = queuedSearchQuery.flatMapLatest { repository.queuedDownloads(it).flow }
        activeDownloads = repository.activeDownloads
        activePausedDownloads = repository.activePausedDownloads
        savedDownloads = repository.savedDownloads.flow
        scheduledDownloads = repository.scheduledDownloads.flow
        cancelledDownloads = repository.cancelledDownloads.flow
        erroredDownloads = repository.erroredDownloads.flow
        viewModelScope.launch(Dispatchers.IO){
            itemFactory.loadExtraCommands()
        }

        pausedAllDownloadsFlow = combine(activeDownloadsCount, queuedDownloadsCount, pausedDownloadsCount, queuedPausedDownloadsCount) { active, queuedTotal, paused, queuedPaused ->
            queueControlState(active, queuedTotal, paused, queuedPaused, isPausingResuming)
        }

        pausedAllDownloads.addSource(pausedAllDownloadsFlow.asLiveData()) {
            pausedAllDownloads.value = it
        }
    }

    fun deleteDownload(id: Long) = viewModelScope.launch(Dispatchers.IO) {
        repository.delete(id)
    }

    suspend fun updateDownload(item: DownloadItem){
        if (sharedPreferences.getBoolean("incognito", false)){
            if (item.status == DownloadRepository.Status.Cancelled.toString() || item.status == DownloadRepository.Status.Error.toString()){
                repository.delete(item.id)
                return
            }
        }

        repository.update(item)
    }

    suspend fun putToSaved(item: DownloadItem) {
        item.status = DownloadRepository.Status.Saved.toString()
        val id = repository.update(item)
        if (item.needsDataUpdating()) {
            continueUpdatingDataInBackground(listOf(id))
        }
    }

    fun failureLogTail(item: DownloadItem): String? {
        if (item.incognito) return null
        return item.logID?.let { dbManager.logDao.failureTail(it) }
    }

    fun getItemByID(id: Long) : DownloadItem {
        return repository.getItemByID(id)
    }

    fun getAllByIDs(ids: List<Long>) : List<DownloadItem> {
        return repository.getAllItemsByIDs(ids)
    }

    fun getHistoryItemById(id: Long) : HistoryItem? {
        return historyRepository.getItem(id)
    }

    fun getDownloadType(t: DownloadType? = null, url: String) : DownloadType =
        itemFactory.getDownloadType(t, url)

    fun createDownloadItemFromResult(result: ResultItem?, url: String = "", givenType: DownloadType) : DownloadItem =
        itemFactory.createDownloadItemFromResult(result, url, givenType)

    fun createResultItemFromDownload(downloadItem: DownloadItem) : ResultItem =
        downloadResult(downloadItem)

    fun createResultItemFromHistory(downloadItem: HistoryItem) : ResultItem =
        historyResult(downloadItem)

    fun createEmptyResultItem(url: String) : ResultItem =
        emptyResult(url)

    fun switchDownloadType(list: List<DownloadItem>, type: DownloadType) : List<DownloadItem> =
        itemFactory.switchDownloadType(list, type)

    fun createDownloadItemFromHistory(historyItem: HistoryItem) : DownloadItem =
        itemFactory.createDownloadItemFromHistory(historyItem)

    fun getFormat(formats: List<Format>, type: DownloadType, url: String? = null, forVideoDownload: Boolean = false, downloadItemContext: DownloadItem? = null) : Format =
        itemFactory.getFormat(formats, type, url, forVideoDownload, downloadItemContext)

    fun getPreferredAudioFormats(formats: List<Format>) : ArrayList<String> =
        itemFactory.getPreferredAudioFormats(formats)

    fun generateCommandFormat(c: CommandTemplate) : Format =
        itemFactory.generateCommandFormat(c)

    suspend fun sortProcessingDownloads(sortBy: String, ascending: Boolean) {
        processingItems.emit(true)
        repository.sortProcessingDownloads(sortBy, ascending)
        processingItems.emit(false)
    }

    fun turnDownloadItemsToProcessingDownloads(itemIDs: List<Long>, deleteExisting : Boolean = false) = viewModelScope.launch(Dispatchers.IO){
        val job = viewModelScope.launch(Dispatchers.IO) {
            repository.deleteProcessing()
            processingItems.emit(true)
            try {
                itemIDs.forEachIndexed { index, it ->
                    val item = repository.getItemByID(it)
                    if (processingItemsJob?.isCancelled == true) throw CancellationException()
                    if (!deleteExisting) item.id = 0
                    item.status = DownloadRepository.Status.Processing.toString()
                    item.rowNumber = index + 1
                    repository.update(item)
                }
                processingItems.emit(false)
            } catch (e: Exception) {
                deleteProcessing()
                processingItems.emit(false)
            }
        }
        processingItemsJob = job
    }

    fun turnHistoryItemsToProcessingDownloads(itemIDs: List<Long>, downloadNow: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        val job = viewModelScope.launch(Dispatchers.IO) {
            repository.deleteProcessing()
            processingItems.emit(true)
            try {
                val toInsert = mutableListOf<DownloadItem>()
                itemIDs.forEachIndexed { index, it ->
                    val item = historyRepository.getItem(it)
                    val downloadItem = createDownloadItemFromHistory(item!!)
                    downloadItem.status = DownloadRepository.Status.Processing.toString()
                    downloadItem.rowNumber = index + 1

                    if (processingItemsJob?.isCancelled == true) {
                        throw CancellationException()
                    }

                    if (downloadNow) {
                        downloadItem.status = DownloadRepository.Status.Queued.toString()
                        queueDownloads(listOf(downloadItem))
                    }else{
                        toInsert.add(downloadItem)
                        //repository.insert(downloadItem)
                    }
                }
                toInsert.chunked(500).forEach { chunked ->
                    repository.insertAll(chunked)
                }

                processingItems.emit(false)
            } catch (e: Exception) {
                deleteProcessing()
                processingItems.emit(false)
            }
        }
        processingItemsJob = job
    }


    fun turnResultItemsToProcessingDownloads(itemIDs: List<Long>, downloadNow: Boolean = false) = viewModelScope.launch(Dispatchers.IO) {
        val job = viewModelScope.launch(Dispatchers.IO) {
            repository.deleteProcessing()
            processingItems.emit(true)
            try {
                val toInsert = mutableListOf<DownloadItem>()
                itemIDs.forEachIndexed { index, id ->
                    val item = resultRepository.getItemByID(id) ?: return@forEachIndexed
                    val preferredType = getDownloadType(url = item.url).toString()
                    val downloadItem = createDownloadItemFromResult(result = item, givenType = DownloadType.valueOf(
                        preferredType
                    ))
                    downloadItem.status = DownloadRepository.Status.Processing.toString()
                    downloadItem.rowNumber = index + 1

                    if (processingItemsJob?.isCancelled == true) {
                        throw CancellationException()
                    }

                    if (downloadNow) {
                        downloadItem.status = DownloadRepository.Status.Queued.toString()
                        queueDownloads(listOf(downloadItem))
                    }else{
                        toInsert.add(downloadItem)
                        //repository.insert(downloadItem)
                    }
                }
                toInsert.chunked(500).forEach { chunked ->
                    repository.insertAll(chunked)
                }
                processingItems.emit(false)
            }catch (e: Exception) {
                deleteProcessing()
                processingItems.emit(false)
            }
        }

        processingItemsJob = job

    }

    fun insert(item: DownloadItem) = viewModelScope.launch(Dispatchers.IO){
        repository.insert(item)
    }

    fun insertAll(items: List<DownloadItem>)= viewModelScope.launch(Dispatchers.IO){
        items.forEach{
            repository.insert(it)
        }
    }

    fun insertToProcessing(items: List<DownloadItem>)= viewModelScope.launch(Dispatchers.IO){
        repository.deleteProcessing()
        items.forEach{
            it.status = DownloadRepository.Status.Processing.toString()
            repository.insert(it)
        }
    }

    fun deleteCancelled() = viewModelScope.launch(Dispatchers.IO) {
        repository.deleteCancelled()
    }

    fun deleteScheduled() = viewModelScope.launch(Dispatchers.IO) {
        repository.deleteScheduled()
    }

    fun deleteErrored() = viewModelScope.launch(Dispatchers.IO) {
        repository.deleteErrored()
    }

    fun deleteQueued() = viewModelScope.launch(Dispatchers.IO) {
        repository.deleteQueued()
    }

    fun deleteSaved() = viewModelScope.launch(Dispatchers.IO) {
        repository.deleteSaved()
    }

    fun deleteProcessing() = viewModelScope.launch(Dispatchers.IO) {
        repository.deleteProcessing()
    }

    fun deleteWithDuplicateStatus() = viewModelScope.launch(Dispatchers.IO) {
        repository.deleteWithDuplicateStatus()
    }

    suspend fun deleteAllWithID(ids: List<Long>) {
        repository.deleteAllWithIDs(ids)
    }

    private fun cancelActiveQueued() = viewModelScope.launch(Dispatchers.IO) {
        processingItemsJob?.apply { cancel(CancellationException()) }
        repository.cancelActiveQueued()
    }

    fun getActiveDownloads() : List<DownloadItem>{
        return repository.getActiveDownloads()
    }

    fun getActiveDownloadsCount() : Int {
        return repository.getActiveDownloadsCount()
    }

    suspend fun resetScheduleTimeForItemsAndStartDownload(items: List<Long>) = CoroutineScope(Dispatchers.IO).launch {
        dbManager.downloadDao.resetScheduleTimeForItems(items)
        repository.startDownloadWorker(emptyList(), application)
    }

    suspend fun resetScheduleItemForAllScheduledItemsAndStartDownload() = CoroutineScope(Dispatchers.IO).launch {
        dbManager.downloadDao.resetScheduleTimeForAllScheduledItems()
        repository.startDownloadWorker(emptyList(), application)
    }

    suspend fun putAtTopOfQueue(ids: List<Long>) {
        dao.putAtTopOfQueue(ids)
    }

    suspend fun putAtBottomOfQueue(ids: List<Long>) {
        dao.putAtBottomOfQueue(ids)
    }


    fun putAtPosition(currentId: Long, targetId: Long) = CoroutineScope(Dispatchers.IO).launch {
        if (currentId == targetId) return@launch

        val move = queueMove(dao.getQueuedDownloadsListIDs(), currentId, targetId) ?: return@launch
        dao.putQueueDownloadAtPosition(move.ids, move.changed.first, move.changed.last)
    }

    fun reQueueDownloadItems(items: List<Long>) = viewModelScope.launch(Dispatchers.IO) {
        dbManager.downloadDao.reQueueDownloadItems(items)
        repository.startDownloadWorker(emptyList(), application)
    }

    suspend fun queueProcessingDownloads(ignoreDuplicates: Boolean = false) : QueueDownloadsResult {
        val processingItems = repository.getAllProcessingDownloads()
        return queueDownloads(processingItems, ignoreDuplicates)
    }

    data class QueueDownloadsResult(
        var message: String,
        var duplicateDownloadIDs : List<AlreadyExistsIDs>
    )

    suspend fun queueDownloads(items: List<DownloadItem>, ignoreDuplicates : Boolean = false) : QueueDownloadsResult {
        val res = DownloadQueueUtil(application).enqueue(items, ignoreDuplicates)

        val idsToUpdateDataInBackground = res.queued
            .filter { it.needsDataUpdating() && it.downloadStartTime > 0 }.map { it.id }
        if (idsToUpdateDataInBackground.isNotEmpty()) continueUpdatingDataInBackground(idsToUpdateDataInBackground)

        if (res.duplicates.isNotEmpty()) alreadyExistsUiState.value = res.duplicates

        return QueueDownloadsResult(res.message, res.duplicates)
    }

    fun getQueuedCollectedFileSize() : Long {
        return repository.getQueuedCollectedFileSize()
    }

    fun getTotalSize(status: List<DownloadRepository.Status>) : LiveData<Int> {
        return dbManager.downloadDao.getDownloadsCountByStatusFlow(status.map { it.toString() }).asLiveData()
    }

    fun checkAllQueuedItemsAreScheduledAfterNow(items: List<Long>, inverted: Boolean, currentStartTime: Long) : Boolean {
        return dbManager.downloadDao.checkAllQueuedItemsAreScheduledAfterNow(items, inverted.toString(), currentStartTime)
    }

    fun getItemIDsNotPresentIn(items: List<Long>, status: List<DownloadRepository.Status>) : List<Long> {
        return dbManager.downloadDao.getDownloadIDsNotPresentInList(items.ifEmpty { listOf(-1L) }, status.map { it.toString() })
    }

    suspend fun moveProcessingToSavedCategory(){
        dao.updateProcessingtoSavedStatus()
    }


    suspend fun updateAllProcessingFormats(selectedItems: List<Long>?, formatTuples : List<MultipleItemFormatTuple>) {
        val items = if (selectedItems.isNullOrEmpty()) {
            repository.getAllProcessingDownloads()
        }else {
            repository.getAllItemsByIDs(selectedItems)
        }

        items.forEach {
            val ft = formatTuples.first { ft -> ft.url == it.url }.formatTuple
            ft.format?.apply {
                it.format = this
            }

            if (it.type == DownloadType.video) {
                it.videoPreferences.audioFormatIDs.clear()
                ft.audioFormats?.map { a -> a.format_id }?.let { list ->
                    it.videoPreferences.audioFormatIDs.addAll(list)
                }
            }

            repository.update(it)
        }

    }

    suspend fun updateProcessingCommandFormat(selectedItems: List<Long>?, format: Format){
        val items = if (selectedItems.isNullOrEmpty()) {
            repository.getAllProcessingDownloads()
        }else {
            repository.getAllItemsByIDs(selectedItems)
        }

        items.forEach {
            it.format = format
            repository.update(it)
        }
    }

    suspend fun updateProcessingContainer(checkedItems: List<Long>?, cont: String) {
        var container = ""
        if (cont != resources.getString(R.string.defaultValue)) {
            container = cont
        }

        if (checkedItems.isNullOrEmpty()) {
            dao.updateProcessingContainer(container)
        }else {
            dao.updateContainerByIds(checkedItems, container)
        }

    }

    suspend fun updateProcessingDownloadPath(selectedItems: List<Long>?, path: String){
        if (selectedItems.isNullOrEmpty()) {
            dao.updateProcessingDownloadPath(path)
        }else {
            dao.updateDownloadPathByIDs(selectedItems, path)
        }
    }

    fun getProcessingDownloads(checkedItems: List<Long>?) : List<DownloadItem> {
        return if (checkedItems.isNullOrEmpty()) {
            repository.getAllProcessingDownloads()
        }else {
            repository.getAllItemsByIDs(checkedItems)
        }

    }

    fun updateDownloadItemFormats(id: Long, list: List<Format>) = viewModelScope.launch(Dispatchers.IO) {
        val item = repository.getItemByID(id)
        item.allFormats.clear()
        item.allFormats.addAll(list)
        item.format = item.format.afterFormatRefresh { getFormat(list, item.type, item.url) }

        runCatching {
            resultRepository.getAllByURL(item.url).forEach {
                it.formats = list
                resultRepository.update(it)
            }
        }
    }

    fun updateProcessingFormatByUrl(url: String, list: List<Format>) = viewModelScope.launch(Dispatchers.IO) {
        val items = repository.getProcessingDownloadsByUrl(url)
        items.forEach { item ->
            item.allFormats.clear()
            item.allFormats.addAll(list)
            item.format = item.format.afterFormatRefresh { getFormat(list, item.type, item.url) }
            repository.update(item)
        }

        kotlin.runCatching {
            resultRepository.getAllByURL(url).forEach {
                it.formats = list
                resultRepository.update(it)
            }
        }
    }

    fun removeUnavailableDownloadAndResultByURL(url: String) = viewModelScope.launch(Dispatchers.IO) {
        repository.deleteProcessingByUrl(url)
        resultRepository.deleteByUrl(url)
    }

    suspend fun continueUpdatingFormatsOnBackground(selectedItems: List<Long>?){
        val allProcessing = repository.getAllProcessingDownloads().map { it.id }

        val ids = if (selectedItems.isNullOrEmpty()) {
            allProcessing
        }else {
            selectedItems
        }

        moveProcessingToSavedCategory()

        val id = System.currentTimeMillis().toInt()
        val workRequest = OneTimeWorkRequestBuilder<UpdateMultipleDownloadsFormatsWorker>()
            .setInputData(
                Data.Builder()
                    .putLongArray("ids", ids.toLongArray())
                    .putLongArray("other_ids_in_bundle", allProcessing.filter { !ids.contains(it) }.toLongArray())
                    .putInt("id", id)
                    .build())
            .addTag("updateFormats")
            .build()
        val context = App.instance
        WorkManager.getInstance(context).enqueueUniqueWork(
            id.toString(),
            ExistingWorkPolicy.REPLACE,
            workRequest
        )

    }

    private fun continueUpdatingDataInBackground(ids: List<Long>){
        val workRequest = OneTimeWorkRequestBuilder<UpdateMultipleDownloadsDataWorker>()
            .setInputData(
                Data.Builder()
                    .putLongArray("ids", ids.toLongArray())
                    .build())
            .addTag("updateData")
            .build()
        val context = App.instance
        WorkManager.getInstance(context).enqueueUniqueWork(
            System.currentTimeMillis().toString(),
            ExistingWorkPolicy.REPLACE,
            workRequest
        )

    }

    suspend fun updateProcessingType(selectedItems: List<Long>?, newType: DownloadType) {
        val processing = if (selectedItems.isNullOrEmpty()) {
            repository.getAllProcessingDownloads()
        }else{
            repository.getAllItemsByIDs(selectedItems)
        }

        processing.apply {
            val new = switchDownloadType(this, newType)
            new.forEach {
                repository.update(it)
            }
        }
    }

    suspend fun updateProcessingDownloadTimeAndQueueScheduled(time: Long, ignoreDuplicates: Boolean = false) : QueueDownloadsResult {
        val processing = repository.getAllProcessingDownloads()
        processing.forEach {
            it.downloadStartTime = time
            it.status = DownloadRepository.Status.Scheduled.toString()
        }
        return queueDownloads(processing, ignoreDuplicates)
    }

    fun checkIfAllProcessingItemsHaveSameType(selectedItems: List<Long>?) : Pair<Boolean, DownloadType> {
        val types = if (!selectedItems.isNullOrEmpty()) {
            dao.getProcessingDownloadTypesByIDs(selectedItems)
        }else {
            dao.getProcessingDownloadTypes()
        }

        if (types.isEmpty()) {
            return Pair(false, DownloadType.command)
        }

        return Pair(types.size == 1, DownloadType.valueOf(types.first()))
    }

    fun checkIfAllProcessingItemsHaveSameContainer(checkedItems: List<Long>?) : Pair<Boolean, String> {
        val containers = if (checkedItems.isNullOrEmpty()) {
            dao.getProcessingDownloadContainers()
        }else {
            dao.getDownloadContainersByIDs(checkedItems)
        }

        return Pair(containers.size == 1, if (containers.isNotEmpty()) containers.first() else "")
    }


    suspend fun updateToStatus(id: Long, status: DownloadRepository.Status) {
        repository.setDownloadStatus(id, status)
    }

    fun getURLsByStatus(list: List<DownloadRepository.Status>) : List<String> {
        return dao.getURLsByStatus(list.map { it.toString() })
    }

    fun getIDsByStatus(list: List<DownloadRepository.Status>) : List<Long> {
        return dao.getIDsByStatus(list.map { it.toString() })
    }

    fun getURLsByIds(list: List<Long>) : List<String> {
        return dao.getURLsByID(list)
    }

    fun getIDsBetweenTwoItems(item1: Long, item2: Long, statuses: List<String>) : List<Long> {
        return dao.getIDsBetweenTwoItems(item1, item2, statuses)
    }

    fun getScheduledIDsBetweenTwoItems(item1: Long, item2: Long) : List<Long> {
        return dao.getScheduledIDsBetweenTwoItems(item1, item2)
    }

    suspend fun updateProcessingIncognito(selectedItems: List<Long>?, incognito: Boolean) {
        if (selectedItems.isNullOrEmpty()) {
            dao.updateProcessingIncognito(incognito)
        }else {
            dao.updateIncognitoByIDs(incognito, selectedItems)
        }
    }

    fun areAllProcessingIncognito(selectedItems: List<Long>?) : Boolean {
        return if (selectedItems.isNullOrEmpty()) {
            dao.getProcessingAsIncognitoCount() > 0
        }else {
            dao.getProcessingAsIncognitoCountByIDs(selectedItems) > 0
        }
    }

    fun applySubdirectoryPreferences(currentTemplate: String): String =
        itemFactory.applySubdirectoryPreferences(currentTemplate)

    fun cancelDownloadOnly(id : Long) {
        RuntimeManager.getInstance().destroyProcessById(id.toString())
        notificationUtil.cancelDownloadNotification(id.toInt())
    }

    suspend fun cancelDownload(id: Long) {
        cancelDownloadOnly(id)
        updateToStatus(id, DownloadRepository.Status.Cancelled)
    }

    suspend fun pauseDownload(id: Long)  {
        cancelDownloadOnly(id)
        updateToStatus(id, DownloadRepository.Status.Paused)
    }

    suspend fun pauseAllDownloads() {
        pausedAllDownloads.value = PausedAllDownloadsState.PROCESSING
        isPausingResuming = true
        WorkManager.getInstance(application).cancelAllWorkByTag("download")
        val activeDownloadsList = withContext(Dispatchers.IO){
            getActiveDownloads()
        }
        activeDownloadsList.forEach {
            cancelDownloadOnly(it.id)
        }
        delay(1000)
        isPausingResuming = false
        withContext(Dispatchers.IO){
            repository.setDownloadStatusMultiple(activeDownloadsList.map { it.id }, DownloadRepository.Status.Paused)
            repository.setDownloadStatusMultiple(dao.getQueuedDownloadIDs(), DownloadRepository.Status.QueuedPaused)
        }
        pausedAllDownloads.value = PausedAllDownloadsState.RESUME
    }

    fun resumeAllDownloads() = viewModelScope.launch {
        pausedAllDownloads.value = PausedAllDownloadsState.PROCESSING
        isPausingResuming = true
        WorkManager.getInstance(application).cancelAllWorkByTag("download")
        val paused = withContext(Dispatchers.IO) {
            dao.getPausedDownloadsList()
        }

        withContext(Dispatchers.IO){
            dbManager.downloadDao.resetPausedToQueued()
            repository.startDownloadWorker(paused, application)
        }
        delay(1000)
        isPausingResuming = false
        pausedAllDownloads.value = PausedAllDownloadsState.PAUSE
    }

    fun deleteAll() = viewModelScope.launch {
        cancelAllDownloadsImpl()
        repository.deleteAll()
    }

    fun cancelAllDownloads() = viewModelScope.launch {
        cancelAllDownloadsImpl()
    }

    private suspend fun cancelAllDownloadsImpl() {
        WorkManager.getInstance(application).cancelAllWorkByTag("download")
        val activeDownloadsList = withContext(Dispatchers.IO){
            getActiveDownloads()
        }
        activeDownloadsList.forEach {
            cancelDownloadOnly(it.id)
        }
        cancelActiveQueued()
    }

    fun resumeDownload(itemID: Long) = viewModelScope.launch {
        kotlin.runCatching {
            val item = withContext(Dispatchers.IO){
                repository.getItemByID(itemID)
            }
            item.status = DownloadRepository.Status.Queued.toString()
            withContext(Dispatchers.IO){
                updateDownload(item)
            }
            putAtTopOfQueue(listOf(itemID))
            withContext(Dispatchers.IO){
                repository.startDownloadWorker(listOf(item), application, false)
            }
        }
    }
}