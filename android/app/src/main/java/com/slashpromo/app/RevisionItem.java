package com.slashpromo.app;

import android.content.Context;
import android.content.Intent;

/** Only the screen owns these snapshots. Reader content never goes into a second question store. */
final class RevisionItem {
    static final String ACCOUNT = "slashview.revision.account";
    static final int UNANSWERED=0, WRONG=1, CORRECT=2, REVISE=3, RECALLED=4;
    interface Target { Intent open(Context context); }

    final String id,section,subject,topic,title;
    final int state;
    final boolean important;
    final Target target;
    RevisionItem(String id,String section,String subject,String topic,String title,
                 int state,boolean important,Target target) {
        this.id=id;
        this.section=section;
        this.subject=subject;
        this.topic=topic==null || topic.trim().isEmpty()?subject:topic;
        this.title=title==null || title.trim().isEmpty()?this.topic:title;
        this.state=state;
        this.important=important;
        this.target=target;
    }
    boolean graded(){return state==WRONG || state==CORRECT;}
    boolean missed(){return state==WRONG || state==REVISE;}
    boolean allowed(ExamPolicy policy,boolean mrcp){
        return section==null?mrcp:policy!=null && policy.allows(section);
    }
}
