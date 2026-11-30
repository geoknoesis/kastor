// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.vocab

import com.geoknoesis.kastor.rdf.Iri

/**
 * FOAF (Friend of a Friend) vocabulary.
 * A vocabulary for describing people and their relationships.
 * 
 * @see <a href="http://xmlns.com/foaf/spec/">FOAF Specification</a>
 */
public object FOAF : Vocabulary {
    public override val namespace: String = "http://xmlns.com/foaf/0.1/"
    public override val prefix: String = "foaf"
    
    // Core classes
    public val Agent: Iri by lazy { term("Agent") }
    public val Person: Iri by lazy { term("Person") }
    public val Organization: Iri by lazy { term("Organization") }
    public val Group: Iri by lazy { term("Group") }
    public val Document: Iri by lazy { term("Document") }
    public val Image: Iri by lazy { term("Image") }
    public val Project: Iri by lazy { term("Project") }
    
    // Core properties
    public val name: Iri by lazy { term("name") }
    public val firstName: Iri by lazy { term("firstName") }
    public val familyName: Iri by lazy { term("familyName") }
    public val givenName: Iri by lazy { term("givenName") }
    public val surname: Iri by lazy { term("surname") }
    public val nick: Iri by lazy { term("nick") }
    public val title: Iri by lazy { term("title") }
    public val homepage: Iri by lazy { term("homepage") }
    public val weblog: Iri by lazy { term("weblog") }
    public val openid: Iri by lazy { term("openid") }
    public val jabberID: Iri by lazy { term("jabberID") }
    public val mbox: Iri by lazy { term("mbox") }
    public val mbox_sha1sum: Iri by lazy { term("mbox_sha1sum") }
    public val gender: Iri by lazy { term("gender") }
    public val birthday: Iri by lazy { term("birthday") }
    public val age: Iri by lazy { term("age") }
    public val knows: Iri by lazy { term("knows") }
    public val based_near: Iri by lazy { term("based_near") }
    public val currentProject: Iri by lazy { term("currentProject") }
    public val pastProject: Iri by lazy { term("pastProject") }
    public val topic: Iri by lazy { term("topic") }
    public val topic_interest: Iri by lazy { term("topic_interest") }
    public val primaryTopic: Iri by lazy { term("primaryTopic") }
    public val made: Iri by lazy { term("made") }
    public val maker: Iri by lazy { term("maker") }
    public val depiction: Iri by lazy { term("depiction") }
    public val depicts: Iri by lazy { term("depicts") }
    public val thumbnail: Iri by lazy { term("thumbnail") }
    public val img: Iri by lazy { term("img") }
    public val logo: Iri by lazy { term("logo") }
    public val member: Iri by lazy { term("member") }
    public val membershipClass: Iri by lazy { term("membershipClass") }
    public val focus: Iri by lazy { term("focus") }
    public val fundedBy: Iri by lazy { term("fundedBy") }
    public val theme: Iri by lazy { term("theme") }
    public val schoolHomepage: Iri by lazy { term("schoolHomepage") }
    public val workInfoHomepage: Iri by lazy { term("workInfoHomepage") }
    public val workplaceHomepage: Iri by lazy { term("workplaceHomepage") }
    public val accountName: Iri by lazy { term("accountName") }
    public val accountServiceHomepage: Iri by lazy { term("accountServiceHomepage") }
    public val holdsAccount: Iri by lazy { term("holdsAccount") }
    public val phone: Iri by lazy { term("phone") }
    public val aimChatID: Iri by lazy { term("aimChatID") }
    public val skypeID: Iri by lazy { term("skypeID") }
    public val icqChatID: Iri by lazy { term("icqChatID") }
    public val yahooChatID: Iri by lazy { term("yahooChatID") }
    public val msnChatID: Iri by lazy { term("msnChatID") }
    public val status: Iri by lazy { term("status") }
    public val publications: Iri by lazy { term("publications") }
    public val geekcode: Iri by lazy { term("geekcode") }
    public val dnaChecksum: Iri by lazy { term("dnaChecksum") }
    public val plan: Iri by lazy { term("plan") }
    public val sha1: Iri by lazy { term("sha1") }
    public val interest: Iri by lazy { term("interest") }
    public val tipjar: Iri by lazy { term("tipjar") }
    public val myersBriggs: Iri by lazy { term("myersBriggs") }
}









