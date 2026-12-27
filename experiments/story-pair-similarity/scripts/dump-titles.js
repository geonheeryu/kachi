// sample.mjs의 입력. 기사마다 제목 한 줄이고 순서는 dump.js와 같음
db.getSiblingDB('kachi_story').story_articles.find({}, { title: 1 }).sort({ attachedAt: 1, _id: 1 }).forEach(d => print(JSON.stringify([d.title])));
