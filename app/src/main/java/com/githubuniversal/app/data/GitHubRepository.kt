package com.githubuniversal.app.data

import com.githubuniversal.app.analysis.CompatibilityReport
import com.githubuniversal.app.compatibility.ProjectAnalysis
import com.githubuniversal.app.compatibility.ToolAssessment

data class GitHubRepository(
    val id: Long,
    val fullName: String,
    val description: String,
    val language: String?,
    val stars: Int,
    val defaultBranch: String,
    val htmlUrl: String
)

data class RepositoryInspection(
    val commitSha: String,
    val analysisTruncated: Boolean,
    val paths: Set<String>,
    val project: ProjectAnalysis,
    val assessment: ToolAssessment,
    val report: CompatibilityReport
)
