package com.anchor.commentdoclinks.navigation

import com.anchor.commentdoclinks.model.ParsedReference
import com.anchor.commentdoclinks.model.ResolutionStatus
import com.anchor.commentdoclinks.resolver.FileSystemLike
import com.anchor.commentdoclinks.resolver.resolveAnchor
import com.anchor.commentdoclinks.resolver.resolveInRoot
import com.anchor.commentdoclinks.resolver.validateReference
import com.anchor.commentdoclinks.services.VfsFileSystem
import com.anchor.commentdoclinks.services.WorkspaceRootService
import com.anchor.commentdoclinks.services.documentLikeFromDocument
import com.intellij.openapi.diagnostic.Logger
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiReferenceBase
import com.intellij.psi.impl.FakePsiElement
import java.awt.Desktop
import java.net.URI

/**
 * A navigable reference living inside a source comment.
 *
 * Attached to the containing [PsiFile] with a file-relative range so IntelliJ
 * renders it as a clickable link (Ctrl/Cmd+Click, Go to Declaration). Resolving
 * opens the target documentation file and lands on the referenced line or
 * heading; external references (issue/API/DOC ticket) resolve to `null` because
 * they have no local target.
 */
class CommentDocReference(
    element: PsiElement,
    private val reference: ParsedReference,
    private val sourceFile: PsiFile,
    private val lineOffset: Int = 0,
) : PsiReferenceBase<PsiElement>(
        element,
        TextRange(reference.start + lineOffset, reference.end + lineOffset),
        true,
    ) {
    override fun resolve(): PsiElement? {
        // Ticket references have no local target. We return a synthetic element
        // whose navigate() opens the configured URL; the browser is only launched
        // on an explicit Ctrl/Cmd+Click (never as a side effect of resolve()).
        if (reference.type == com.anchor.commentdoclinks.model.ReferenceType.TICKET) {
            return reference.url?.let { TicketUrlTarget(sourceFile, it, reference.label) }
        }

        val project = sourceFile.project
        val virtualFile = sourceFile.virtualFile ?: return null
        val root = WorkspaceRootService(project).resolveWorkspaceRoot(virtualFile) ?: return null
        LOG.debug("FORWARD resolve: root=$root file=${reference.file} anchor=${reference.anchor}")

        val fs: FileSystemLike = VfsFileSystem()
        val result = validateReference(reference, { rel -> resolveInRoot(root, rel) }, fs)
        LOG.debug("FORWARD validate: status=${result.status} targetPath=${result.targetPath}")

        if (result.status == ResolutionStatus.EXTERNAL || result.targetPath == null) {
            LOG.info("CDL FORWARD: no local target (status=${result.status}, targetPath=${result.targetPath}) for '${reference.file}'")
            return null
        }

        val targetFile = LocalFileSystem.getInstance().refreshAndFindFileByPath(result.targetPath)
        LOG.info("CDL FORWARD: targetVf=${targetFile?.path} for '${reference.file}#${reference.anchor ?: ""}'")
        if (targetFile == null) return null
        val targetPsi = PsiManager.getInstance(project).findFile(targetFile)
        LOG.debug("FORWARD targetPsi=${targetPsi?.virtualFile?.path}")
        if (targetPsi == null) return null

        if (reference.line != null) {
            return elementAtLine(targetPsi, reference.line - 1)
        }

        if (reference.anchor != null) {
            val document = targetPsi.viewProvider.document ?: return targetPsi
            val location = resolveAnchor(documentLikeFromDocument(document), reference.anchor)
            if (location != null) {
                return elementAtLine(targetPsi, location.line)
            }
        }

        return targetPsi
    }

    private fun elementAtLine(
        file: PsiFile,
        line: Int,
    ): PsiElement? {
        val document = file.viewProvider.document ?: return file
        if (line < 0 || line >= document.lineCount) return file
        val offset = document.getLineStartOffset(line)
        return file.findElementAt(offset) ?: file
    }

    /**
     * Lightweight, navigable stand-in for an external ticket reference. It has no
     * real PSI location; navigating to it opens [url] in the default browser.
     */
    private class TicketUrlTarget(
        private val containingFile: PsiFile,
        private val url: String,
        private val label: String?,
    ) : FakePsiElement() {
        override fun getProject(): com.intellij.openapi.project.Project = containingFile.project

        override fun getParent(): PsiElement = containingFile

        override fun canNavigate(): Boolean = true

        override fun canNavigateToSource(): Boolean = true

        override fun getName(): String = label ?: "Ticket reference"

        override fun getPresentation(): ItemPresentation =
            object : ItemPresentation {
                override fun getPresentableText(): String = label ?: "Ticket reference"

                override fun getLocationString(): String? = null

                override fun getIcon(unused: Boolean) = null
            }

        override fun navigate(requestFocus: Boolean) {
            runCatching {
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().browse(URI(url))
                }
            }
        }
    }

    override fun getVariants(): Array<com.intellij.codeInsight.lookup.LookupElement> =
        com.intellij.codeInsight.lookup.LookupElement.EMPTY_ARRAY

    companion object {
        private val LOG = Logger.getInstance(CommentDocReference::class.java)
    }
}
