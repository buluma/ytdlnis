package com.deniscerri.ytdl.ui.more

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.deniscerri.ytdl.R
import com.deniscerri.ytdl.database.enums.DownloadType
import com.deniscerri.ytdl.util.DownloadRule
import com.deniscerri.ytdl.util.DownloadRules
import com.deniscerri.ytdl.util.FileUtil
import com.deniscerri.ytdl.util.GroupedListUtil
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar

private val networks = mapOf(null to R.string.rule_any_network, true to R.string.rule_metered, false to R.string.rule_unmetered)
private val subtitles = mapOf("" to R.string.rule_inherit, "off" to R.string.disabled,
    "save" to R.string.save_subs, "embed" to R.string.embed_subtitles)
private val types = mapOf(DownloadType.video to R.string.video, DownloadType.audio to R.string.audio)

private fun folderLabel(path: String) =
    if (FileUtil.isForeignProvider(path)) android.net.Uri.decode(path) else FileUtil.formatPath(path)

private fun Fragment.qualities(type: DownloadType): Map<String, String> {
    val video = type == DownloadType.video
    val ids = resources.getStringArray(if (video) R.array.video_formats_values else R.array.audio_formats_values)
    val names = resources.getStringArray(if (video) R.array.video_formats else R.array.audio_formats)
    return mapOf("" to getString(R.string.rule_inherit)) + ids.zip(names)
}

class DownloadRulesFragment : Fragment(R.layout.fragment_download_rules) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val store = DownloadRules(requireContext())
        val list = view.findViewById<LinearLayout>(R.id.rule_list)
        view.findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { findNavController().navigateUp() }
        fun edit(type: DownloadType, index: Int = -1) {
            findNavController().navigate(R.id.downloadRuleEditorFragment, bundleOf("type" to type.name, "index" to index))
        }
        view.findViewById<Button>(R.id.rule_add).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.rule_add)
                .setItems(types.values.map { getString(it) }.toTypedArray()) { _, which -> edit(types.keys.elementAt(which)) }
                .show()
        }

        fun render() {
            val rules = store.rules.toMutableList()
            list.removeAllViews()
            rules.forEachIndexed { index, rule ->
                val row = layoutInflater.inflate(R.layout.download_rule_row, list, false)
                row.background = GroupedListUtil.background(requireContext(), index == 0, index == rules.lastIndex)
                row.findViewById<TextView>(R.id.rule_title).text = getString(R.string.rule_title,
                    getString(types.getValue(rule.type)), rule.domain.ifEmpty { getString(R.string.rule_any_site) })
                val conditions = listOfNotNull(
                    if (!rule.enabled) getString(R.string.disabled) else null,
                    rule.playlist.takeIf { it.isNotBlank() }?.let { getString(R.string.playlist) + ": " + it },
                    getString(networks.getValue(rule.metered))
                )
                val actions = listOfNotNull(
                    rule.quality.takeIf { it.isNotEmpty() }?.let { qualities(rule.type)[it] },
                    rule.container.takeIf { it.isNotEmpty() },
                    rule.subtitles.takeIf { it.isNotEmpty() }?.let { getString(R.string.subtitles) + ": " + getString(subtitles.getValue(it)) },
                    rule.folder.takeIf { it.isNotEmpty() }?.let { folderLabel(it) }
                )
                row.findViewById<TextView>(R.id.rule_summary).text =
                    conditions.joinToString(" · ") + "\n" + actions.joinToString(" · ")
                row.setOnClickListener { edit(rule.type, index) }
                row.findViewById<Button>(R.id.rule_raise).apply {
                    isVisible = index > 0
                    setOnClickListener {
                        rules.add(index - 1, rules.removeAt(index))
                        store.rules = rules
                        render()
                    }
                }
                list.addView(row)
            }
        }
        render()
    }
}

class DownloadRuleEditorFragment : Fragment(R.layout.fragment_download_rule_editor) {
    private var folder = ""
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            requireContext().contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            folder = uri.toString()
            showFolder(requireView())
        } catch (_: SecurityException) {
            Snackbar.make(requireView(), R.string.rule_folder_error, Snackbar.LENGTH_LONG).show()
        }
    }

    private fun showFolder(view: View) {
        view.findViewById<Button>(R.id.rule_folder).text = if (folder.isEmpty()) getString(R.string.rule_folder)
            else folderLabel(folder)
        view.findViewById<Button>(R.id.rule_reset_folder).isVisible = folder.isNotEmpty()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("folder", folder)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val store = DownloadRules(requireContext())
        val rules = store.rules.toMutableList()
        val index = requireArguments().getInt("index", -1)
        val type = DownloadType.valueOf(requireNotNull(requireArguments().getString("type")))
        val rule = rules.getOrNull(index) ?: DownloadRule(type = type)
        val video = type == DownloadType.video
        view.findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = getString(R.string.rule_title, getString(R.string.download_rules), getString(types.getValue(type)))
            setNavigationOnClickListener { findNavController().navigateUp() }
        }
        val enabled = view.findViewById<MaterialSwitch>(R.id.rule_enabled)
        val domain = view.findViewById<EditText>(R.id.rule_domain)
        val playlist = view.findViewById<EditText>(R.id.rule_playlist)
        enabled.isChecked = rule.enabled
        domain.setText(rule.domain)
        playlist.setText(rule.playlist)
        fun <T> choice(id: Int, options: Map<T, String>, selected: T): () -> T {
            val spinner = view.findViewById<Spinner>(id)
            spinner.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, options.values.toList())
            spinner.setSelection(options.keys.indexOf(selected).coerceAtLeast(0))
            return { options.keys.elementAt(spinner.selectedItemPosition) }
        }
        val network = choice(R.id.rule_network, networks.mapValues { getString(it.value) }, rule.metered)
        val quality = choice(R.id.rule_quality, qualities(type), rule.quality)
        if (video && androidx.preference.PreferenceManager.getDefaultSharedPreferences(requireContext())
                .getBoolean("compatible_video", false)) {
            view.findViewById<TextView>(R.id.rule_container_label).setText(R.string.rule_compatible_container)
        }
        val containers = resources.getStringArray(if (video) R.array.video_containers_values else R.array.audio_containers_values)
        val container = choice(R.id.rule_container, containers.filterNot { it == "gif" }.associateWith {
            it.ifEmpty { getString(R.string.rule_inherit) }
        }, rule.container)
        val subs = choice(R.id.rule_subtitles, subtitles.mapValues { getString(it.value) }, rule.subtitles)
        view.findViewById<View>(R.id.rule_subtitles).isVisible = video
        view.findViewById<View>(R.id.rule_subtitles_label).isVisible = video
        folder = savedInstanceState?.getString("folder") ?: rule.folder
        showFolder(view)
        view.findViewById<Button>(R.id.rule_folder).setOnClickListener { picker.launch(null) }
        view.findViewById<Button>(R.id.rule_reset_folder).setOnClickListener {
            folder = ""
            showFolder(view)
        }
        view.findViewById<Button>(R.id.rule_save).setOnClickListener {
            val host = domain.text.toString().trim().trimEnd('.').lowercase()
            if (host.isNotEmpty() && !android.util.Patterns.DOMAIN_NAME.matcher(host).matches()) {
                domain.error = getString(R.string.rule_invalid_domain)
                domain.requestFocus()
                return@setOnClickListener
            }
            if (listOf(quality(), container(), subs(), folder).all { it.isEmpty() }) {
                Snackbar.make(view, R.string.rule_no_action, Snackbar.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val updated = DownloadRule(type, host, playlist.text.toString().trim(), network(),
                quality(), container(), subs(), folder, enabled.isChecked)
            if (index in rules.indices) rules[index] = updated else rules.add(updated)
            store.rules = rules
            findNavController().navigateUp()
        }
        view.findViewById<Button>(R.id.rule_delete).apply {
            isVisible = index in rules.indices
            setOnClickListener {
                MaterialAlertDialogBuilder(context)
                    .setMessage(R.string.rule_delete_confirm)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.rule_delete) { _, _ ->
                        rules.removeAt(index)
                        store.rules = rules
                        findNavController().navigateUp()
                    }.show()
            }
        }
    }
}
