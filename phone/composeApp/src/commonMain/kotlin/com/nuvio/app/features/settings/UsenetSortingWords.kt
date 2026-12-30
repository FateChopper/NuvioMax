package com.nuvio.app.features.settings

import com.nuvio.app.features.library.localizedStringOrDefault
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.usenet_ranking_problem_a_quality_appears_twice_in
import nuvio.composeapp.generated.resources.usenet_ranking_problem_choose_a_supported_language
import nuvio.composeapp.generated.resources.usenet_ranking_problem_choose_distinct_sorting_priorities
import nuvio.composeapp.generated.resources.usenet_ranking_problem_conditions_need_a_value_of
import nuvio.composeapp.generated.resources.usenet_ranking_problem_each_rule_needs_18_conditions
import nuvio.composeapp.generated.resources.usenet_ranking_problem_each_rule_needs_a_name
import nuvio.composeapp.generated.resources.usenet_ranking_problem_each_tier_needs_a_short
import nuvio.composeapp.generated.resources.usenet_ranking_problem_enter_a_positive_number_or
import nuvio.composeapp.generated.resources.usenet_ranking_problem_invalid_regex_use_regular_expressions
import nuvio.composeapp.generated.resources.usenet_ranking_problem_invalid_tier_resolution
import nuvio.composeapp.generated.resources.usenet_ranking_problem_languages_must_use_lowercase_codes
import nuvio.composeapp.generated.resources.usenet_ranking_problem_minimum_remaining_results_must_be
import nuvio.composeapp.generated.resources.usenet_ranking_problem_operator_is_not_supported_for
import nuvio.composeapp.generated.resources.usenet_ranking_problem_preferred_sizes_must_be_between
import nuvio.composeapp.generated.resources.usenet_ranking_problem_profile_name_must_contain_180
import nuvio.composeapp.generated.resources.usenet_ranking_problem_regex_patterns_may_contain_at
import nuvio.composeapp.generated.resources.usenet_ranking_problem_results_per_category_must_be
import nuvio.composeapp.generated.resources.usenet_ranking_problem_rule
import nuvio.composeapp.generated.resources.usenet_ranking_problem_rule_scores_must_be_between
import nuvio.composeapp.generated.resources.usenet_ranking_problem_save_a_custom_profile_before
import nuvio.composeapp.generated.resources.usenet_ranking_problem_the_profile_is_too_large
import nuvio.composeapp.generated.resources.usenet_ranking_problem_this_is_not_a_nuvio
import nuvio.composeapp.generated.resources.usenet_ranking_problem_unsupported_profile_version
import nuvio.composeapp.generated.resources.usenet_ranking_problem_use_at_most_24_quality
import nuvio.composeapp.generated.resources.usenet_ranking_problem_use_at_most_80_rules
import nuvio.composeapp.generated.resources.usenet_ranking_word_1080p_bluray_encode
import nuvio.composeapp.generated.resources.usenet_ranking_word_4k_bluray_encode
import nuvio.composeapp.generated.resources.usenet_ranking_word_720p_and_hd
import nuvio.composeapp.generated.resources.usenet_ranking_word_avoid_heavily_compressed_groups_when
import nuvio.composeapp.generated.resources.usenet_ranking_word_avoid_labelled_upscales_when_alternatives
import nuvio.composeapp.generated.resources.usenet_ranking_word_balanced
import nuvio.composeapp.generated.resources.usenet_ranking_word_best_quality
import nuvio.composeapp.generated.resources.usenet_ranking_word_bluray_leading_groups
import nuvio.composeapp.generated.resources.usenet_ranking_word_efficient_video_codec
import nuvio.composeapp.generated.resources.usenet_ranking_word_heavily_compressed_release_group
import nuvio.composeapp.generated.resources.usenet_ranking_word_hybrid_hdr_dolby_vision
import nuvio.composeapp.generated.resources.usenet_ranking_word_lossless_immersive_audio
import nuvio.composeapp.generated.resources.usenet_ranking_word_my_profile
import nuvio.composeapp.generated.resources.usenet_ranking_word_new_rule
import nuvio.composeapp.generated.resources.usenet_ranking_word_other_known_hd
import nuvio.composeapp.generated.resources.usenet_ranking_word_prefer_aac_or_dolby_digital
import nuvio.composeapp.generated.resources.usenet_ranking_word_prefer_avc_video
import nuvio.composeapp.generated.resources.usenet_ranking_word_prefer_hd_without_hdr_or
import nuvio.composeapp.generated.resources.usenet_ranking_word_remux_established_groups
import nuvio.composeapp.generated.resources.usenet_ranking_word_remux_leading_groups
import nuvio.composeapp.generated.resources.usenet_ranking_word_remux_other_recommended_groups
import nuvio.composeapp.generated.resources.usenet_ranking_word_repack_proper
import nuvio.composeapp.generated.resources.usenet_ranking_word_smaller_files
import nuvio.composeapp.generated.resources.usenet_ranking_word_upscale_ai_label
import nuvio.composeapp.generated.resources.usenet_ranking_word_web_established_groups
import nuvio.composeapp.generated.resources.usenet_ranking_word_web_leading_groups
import nuvio.composeapp.generated.resources.usenet_ranking_word_web_other_recommended_groups
import org.jetbrains.compose.resources.getString

/** What the built-in sorting profiles, tiers and rules are called. They are saved and exported in English. */
private val SortingNames = mapOf(
    "My profile" to Res.string.usenet_ranking_word_my_profile,
    "New rule" to Res.string.usenet_ranking_word_new_rule,
    "Remux • leading groups" to Res.string.usenet_ranking_word_remux_leading_groups,
    "Remux • established groups" to Res.string.usenet_ranking_word_remux_established_groups,
    "Remux • other recommended groups" to Res.string.usenet_ranking_word_remux_other_recommended_groups,
    "WEB • leading groups" to Res.string.usenet_ranking_word_web_leading_groups,
    "WEB • established groups" to Res.string.usenet_ranking_word_web_established_groups,
    "WEB • other recommended groups" to Res.string.usenet_ranking_word_web_other_recommended_groups,
    "Blu-ray • leading groups" to Res.string.usenet_ranking_word_bluray_leading_groups,
    "Avoid heavily compressed groups when alternatives exist" to Res.string.usenet_ranking_word_avoid_heavily_compressed_groups_when,
    "Avoid labelled upscales when alternatives exist" to Res.string.usenet_ranking_word_avoid_labelled_upscales_when_alternatives,
    "Heavily compressed release group" to Res.string.usenet_ranking_word_heavily_compressed_release_group,
    "Repack / proper" to Res.string.usenet_ranking_word_repack_proper,
    "Hybrid HDR / Dolby Vision" to Res.string.usenet_ranking_word_hybrid_hdr_dolby_vision,
    "Lossless / immersive audio" to Res.string.usenet_ranking_word_lossless_immersive_audio,
    "Upscale / AI label" to Res.string.usenet_ranking_word_upscale_ai_label,
    "4K Blu-ray encode" to Res.string.usenet_ranking_word_4k_bluray_encode,
    "1080p Blu-ray encode" to Res.string.usenet_ranking_word_1080p_bluray_encode,
    "720p and HD" to Res.string.usenet_ranking_word_720p_and_hd,
    "Other known HD" to Res.string.usenet_ranking_word_other_known_hd,
    "Balanced" to Res.string.usenet_ranking_word_balanced,
    "Best Quality" to Res.string.usenet_ranking_word_best_quality,
    "Smaller Files" to Res.string.usenet_ranking_word_smaller_files,
    "Efficient video codec" to Res.string.usenet_ranking_word_efficient_video_codec,
    "Prefer HD without HDR or Dolby Vision labels" to Res.string.usenet_ranking_word_prefer_hd_without_hdr_or,
    "Prefer AVC video" to Res.string.usenet_ranking_word_prefer_avc_video,
    "Prefer AAC or Dolby Digital Plus audio" to Res.string.usenet_ranking_word_prefer_aac_or_dolby_digital,
)

/** What can be wrong with a sorting profile. */
private val SortingProblems = mapOf(
    "Unsupported profile version" to Res.string.usenet_ranking_problem_unsupported_profile_version,
    "Profile name must contain 1–80 characters" to Res.string.usenet_ranking_problem_profile_name_must_contain_180,
    "Use at most 24 quality tiers" to Res.string.usenet_ranking_problem_use_at_most_24_quality,
    "Each tier needs a short name" to Res.string.usenet_ranking_problem_each_tier_needs_a_short,
    "Invalid tier resolution" to Res.string.usenet_ranking_problem_invalid_tier_resolution,
    "A quality appears twice in a tier" to Res.string.usenet_ranking_problem_a_quality_appears_twice_in,
    "Choose distinct sorting priorities" to Res.string.usenet_ranking_problem_choose_distinct_sorting_priorities,
    "Languages must use lowercase codes such as en, ja or multi" to Res.string.usenet_ranking_problem_languages_must_use_lowercase_codes,
    "Preferred sizes must be between 0 and 1000 GB" to Res.string.usenet_ranking_problem_preferred_sizes_must_be_between,
    "Results per category must be between 0 and 20; 0 disables the limit" to Res.string.usenet_ranking_problem_results_per_category_must_be,
    "Use at most 80 rules" to Res.string.usenet_ranking_problem_use_at_most_80_rules,
    "Conditions need a value of at most 512 characters" to Res.string.usenet_ranking_problem_conditions_need_a_value_of,
    "Operator is not supported for this field" to Res.string.usenet_ranking_problem_operator_is_not_supported_for,
    "Enter a positive number or zero" to Res.string.usenet_ranking_problem_enter_a_positive_number_or,
    "Regex patterns may contain at most 256 characters" to Res.string.usenet_ranking_problem_regex_patterns_may_contain_at,
    "Invalid regex. Use regular expressions without lookaround or backreferences" to Res.string.usenet_ranking_problem_invalid_regex_use_regular_expressions,
    "Each rule needs a name of at most 80 characters" to Res.string.usenet_ranking_problem_each_rule_needs_a_name,
    "Rule scores must be between -10000 and 10000" to Res.string.usenet_ranking_problem_rule_scores_must_be_between,
    "Each rule needs 1–8 conditions" to Res.string.usenet_ranking_problem_each_rule_needs_18_conditions,
    "Minimum remaining results must be between 0 and 200" to Res.string.usenet_ranking_problem_minimum_remaining_results_must_be,
    "Choose a supported language" to Res.string.usenet_ranking_problem_choose_a_supported_language,
    "Save a custom profile before selecting it" to Res.string.usenet_ranking_problem_save_a_custom_profile_before,
    "The profile is too large" to Res.string.usenet_ranking_problem_the_profile_is_too_large,
    "This is not a Nuvio sorting profile" to Res.string.usenet_ranking_problem_this_is_not_a_nuvio,
)

private val RuleProblem = Regex("""Rule (\d+) \((.*)\): (.*)""")

/** [name] in the app's language when it is one of the app's own; the names people gave stay as they are. */
internal fun sortingName(name: String): String =
    SortingNames[name]?.let { localizedStringOrDefault(it, name) } ?: name

internal fun sortingProblem(message: String): String {
    RuleProblem.matchEntire(message)?.destructured?.let { (number, name, problem) ->
        return runCatching {
            runBlocking { getString(Res.string.usenet_ranking_problem_rule, number, sortingName(name), sortingProblem(problem)) }
        }.getOrDefault(message)
    }
    return SortingProblems[message]?.let { localizedStringOrDefault(it, message) } ?: message
}
