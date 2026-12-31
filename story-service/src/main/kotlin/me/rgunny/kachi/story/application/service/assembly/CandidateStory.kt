package me.rgunny.kachi.story.application.service.assembly

import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.StoryArticle

/**
 * 새 기사와 가장 가까운 기사([bestArticle])와의 코사인을 점수로 갖는 후보 story 하나.
 */
class CandidateStory(
    val story: Story,
    val score: Double,
    val bestArticle: StoryArticle
)
