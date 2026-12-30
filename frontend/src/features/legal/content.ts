/**
 * The text of the privacy notice and the terms of use. Written from what the app really does today.
 * When the behaviour changes (for example how long files are kept), change this text AND the version in
 * application.yml (app.legal.*-version), so new sign-ups record the right version.
 */
export type Section = { heading: string; paragraphs?: string[]; items?: string[] }
export type Document = { title: string; updated: string; intro: string; sections: Section[] }
export type Language = 'en' | 'ar'

export const VERSION_DATE = '2026-12-31'

const privacyEn: Document = {
  title: 'Privacy notice',
  updated: 'Version 2026-12-31',
  intro:
    'SPLIT is a small private tool for editing audio, run by one person for people who were invited. This page says what we keep about you and why.',
  sections: [
    {
      heading: 'What we keep',
      items: [
        'Your e-mail address.',
        'Your password, only as a one-way hash. Nobody, including the person who runs SPLIT, can read it.',
        'If you sign in with Google: Google’s id for your account and your e-mail address. We do not keep your name or picture.',
        'The audio files you upload and the files made from them (edits, mixes, joined clips, parts and voiceovers), with their name, length and size.',
        'How much you used the features that have limits, such as how many songs you split and how much text you turned into voice.',
        'Which terms and privacy version you accepted, and when.',
        'Security records: when you signed in, failed sign-in attempts and sign-in sessions (as hashes, never the secret itself).',
        'Short technical logs kept by our hosting services, such as the time and IP address of a request. We use them only to keep the service safe and working.',
      ],
    },
    {
      heading: 'What we do not do',
      items: [
        'We do not listen to your audio or look at your file names. The person who runs SPLIT sees only counts and sizes of your files in the admin page, never their content or names.',
        'We do not sell or share your data, show ads or use analytics or tracking tools.',
        'We do not send marketing e-mail. We send only what the service needs: confirm your address, reset a password, and notices about your account.',
      ],
    },
    {
      heading: 'How long we keep it',
      paragraphs: [
        'Your account stays until you delete it. A file you upload is converted to an MP3 clip at once. A finished clip is deleted automatically 30 days after it was made or last edited. We e-mail you about 7 days and 2 days before, and nothing is deleted unless that second reminder was sent. A deleted clip cannot be brought back.',
        'You can delete a file at any time, and you can delete your whole account from the Account page. That removes your account, your files from storage, and your sessions and consent records.',
        'Two things can remain after that: a line in the admin log that says an account was deleted (it contains the e-mail address), and a ban entry if the account was banned, so the ban cannot be skipped by signing up again.',
      ],
    },
    {
      heading: 'Cookies and storage in your browser',
      items: [
        'One sign-in cookie that is needed to keep you signed in. It is not readable by scripts and is used for nothing else.',
        'A short technical cookie while you sign in with Google.',
        'Your language choice, saved in your browser.',
      ],
    },
    {
      heading: 'Who helps us run the service',
      paragraphs: [
        'We use these services, and your data passes through them only to run SPLIT: Vercel (the website), Render (the server), Neon (the database, in Frankfurt), Cloudflare (domain, and private file storage) and Resend (sending e-mail). If you use Google sign-in, Google also sees that you signed in.',
        'If you split a clip into parts (voice, music, instruments), that one file is processed by Modal, a computing service, on servers that may be outside your country. It gets temporary links to read the clip and write the parts, not your name or e-mail address. The parts are deleted after 24 hours unless you save them as clips.',
        'If you use voiceover, the text you write is sent to Google (the Gemini service) to make the voice. Google may use it to improve its services, so do not write anything private. We delete the text once the voice is made or has failed; the first words stay as the title of the clip.',
      ],
    },
    {
      heading: 'Your rights',
      paragraphs: [
        'You can ask to see, correct or delete what we keep about you. Deleting your account from the Account page does the last one by itself. For anything else, ask the person who invited you.',
        'SPLIT is not meant for children.',
      ],
    },
    {
      heading: 'Changes',
      paragraphs: [
        'If this page changes in a way that matters, we change the version above, and people who sign up afterwards accept the new one.',
      ],
    },
  ],
}

const termsEn: Document = {
  title: 'Terms of use',
  updated: 'Version 2026-12-31',
  intro: 'These are the rules for using SPLIT. By creating an account you accept them.',
  sections: [
    {
      heading: 'What SPLIT is',
      paragraphs: [
        'SPLIT is a private tool for working with audio: edit it and add effects, clean noise, mix and join clips, split a song into its parts, and turn written text into voice. It is open to invited people only, and it is free while it is being tested.',
      ],
    },
    {
      heading: 'Your files are your responsibility',
      items: [
        'Upload only files you are allowed to use: your own recordings, or music and sound you have the rights to edit.',
        'Do not use voiceover to pretend to be a real person or to mislead anyone.',
        'Do not upload anything illegal, or anything that breaks someone else’s copyright, privacy or rights.',
        'You keep all rights to your files. We only store and process them to give you the edited result.',
      ],
    },
    {
      heading: 'Using the service fairly',
      items: [
        'Do not try to break, overload or get around the service, its limits or its security.',
        'Do not share your sign-in or an invite code in public.',
        'Each account has limits: on the number and size of files, the length of a song to split, and how much you can split or turn into voice in a day. They can change, and a feature that costs money may pause until the month ends.',
        'If you share one account with people you trust, all of you see and can delete everything in it, you share its limits, and you are all responsible for what is done with it.',
      ],
    },
    {
      heading: 'Suspending and deleting',
      paragraphs: [
        'The person who runs SPLIT can suspend, ban or delete an account that breaks these rules, and can delete files that do. You can delete your own account at any time from the Account page.',
      ],
    },
    {
      heading: 'No guarantee',
      paragraphs: [
        'SPLIT is provided as it is, without a promise that it will always work or that nothing will be lost. Keep your original files. The service may change, pause or stop.',
      ],
    },
    {
      heading: 'Changes',
      paragraphs: ['If these terms change in a way that matters, we change the version above.'],
    },
  ],
}

const privacyAr: Document = {
  title: 'إشعار الخصوصية',
  updated: 'الإصدار 2026-12-31',
  intro:
    'SPLIT أداة خاصة صغيرة لتحرير الصوت، يديرها شخص واحد للمدعوّين فقط. توضّح هذه الصفحة ما نحتفظ به عنك ولماذا.',
  sections: [
    {
      heading: 'ما الذي نحتفظ به',
      items: [
        'عنوان بريدك الإلكتروني.',
        'كلمة المرور على هيئة بصمة أحادية الاتجاه فقط. لا أحد يستطيع قراءتها، حتى من يدير SPLIT.',
        'إن سجّلت الدخول بحساب Google: معرّف حسابك لدى Google وبريدك الإلكتروني. لا نحتفظ باسمك ولا بصورتك.',
        'الملفات الصوتية التي ترفعها وما ينتج عنها (تعديلات ومزج ومقاطع مدمجة وأجزاء وتعليقات صوتية)، مع اسم الملف ومدته وحجمه.',
        'مقدار استخدامك للمزايا المحدودة، مثل عدد الأغاني التي فصلتها وحجم النص الذي حوّلته إلى صوت.',
        'إصدار الشروط والخصوصية الذي وافقت عليه ووقت الموافقة.',
        'سجلات أمان: أوقات الدخول ومحاولات الدخول الفاشلة وجلسات الدخول (كبصمات، ولا نحتفظ بالسر نفسه).',
        'سجلات تقنية قصيرة تحتفظ بها خدمات الاستضافة، مثل وقت الطلب وعنوان IP. نستخدمها فقط لإبقاء الخدمة آمنة وتعمل.',
      ],
    },
    {
      heading: 'ما الذي لا نفعله',
      items: [
        'لا نستمع إلى صوتك ولا نطّلع على أسماء ملفاتك. يرى من يدير SPLIT في صفحة الإدارة أعداد ملفاتك وأحجامها فقط، ولا يرى محتواها ولا أسماءها.',
        'لا نبيع بياناتك ولا نشاركها، ولا نعرض إعلانات، ولا نستخدم أدوات تحليل أو تتبّع.',
        'لا نرسل رسائل تسويقية. نرسل فقط ما تحتاجه الخدمة: تأكيد بريدك، وإعادة تعيين كلمة المرور، وإشعارات عن حسابك.',
      ],
    },
    {
      heading: 'إلى متى نحتفظ بها',
      paragraphs: [
        'يبقى حسابك حتى تحذفه أنت. والملف الذي ترفعه يُحوَّل فورًا إلى مقطع MP3. أما المقطع الجاهز فيُحذف تلقائيًا بعد 30 يومًا من إنشائه أو آخر تعديل عليه. نرسل لك تذكيرًا قبل ذلك بنحو 7 أيام ثم بيومين، ولا يُحذف شيء ما لم يُرسل التذكير الثاني. المقطع المحذوف لا يمكن استرجاعه.',
        'يمكنك حذف أي ملف في أي وقت، وحذف حسابك كله من صفحة الحساب. وهذا يزيل حسابك وملفاتك من التخزين وجلساتك وسجلات موافقتك.',
        'قد يبقى بعد ذلك أمران: سطر في سجل الإدارة يقول إن حسابًا حُذف (ويحتوي البريد الإلكتروني)، وقيد حظر إن كان الحساب محظورًا، حتى لا يُتجاوز الحظر بالتسجيل من جديد.',
      ],
    },
    {
      heading: 'ملفات الارتباط والتخزين في متصفحك',
      items: [
        'ملف ارتباط واحد لتسجيل الدخول، يلزم لإبقائك مسجّلًا. لا تستطيع السكربتات قراءته ولا يُستخدم في شيء آخر.',
        'ملف ارتباط تقني قصير أثناء الدخول بحساب Google.',
        'اختيارك للغة، ويُحفظ في متصفحك.',
      ],
    },
    {
      heading: 'من يساعدنا في تشغيل الخدمة',
      paragraphs: [
        'نستخدم هذه الخدمات، وتمرّ بياناتك بها لتشغيل SPLIT فقط: Vercel (الموقع)، وRender (الخادم)، وNeon (قاعدة البيانات في فرانكفورت)، وCloudflare (النطاق وتخزين الملفات الخاص)، وResend (إرسال البريد). وإن استخدمت الدخول بـ Google فإن Google يعلم أيضًا أنك سجّلت الدخول.',
        'وإن فصلت مقطعًا إلى أجزاء (صوت، موسيقى، آلات) فإن هذا الملف وحده تعالجه Modal، وهي خدمة حوسبة، على خوادم قد تكون خارج بلدك. تحصل على روابط مؤقتة لقراءة المقطع وكتابة الأجزاء، لا على اسمك ولا بريدك. وتُحذف الأجزاء بعد 24 ساعة ما لم تحفظها كمقاطع.',
        'وإن استخدمت التعليق الصوتي فإن النص الذي تكتبه يُرسل إلى Google (خدمة Gemini) لصنع الصوت. وقد تستخدمه Google لتحسين خدماتها، فلا تكتب أي شيء خاص. ونحذف النص بعد صنع الصوت أو فشله، وتبقى كلماته الأولى عنوانًا للمقطع.',
      ],
    },
    {
      heading: 'حقوقك',
      paragraphs: [
        'يمكنك أن تطلب الاطلاع على ما نحتفظ به عنك أو تصحيحه أو حذفه. وحذف حسابك من صفحة الحساب ينفّذ الأخير بنفسه. ولأي شيء آخر اسأل من دعاك.',
        'SPLIT غير موجّه للأطفال.',
      ],
    },
    {
      heading: 'التغييرات',
      paragraphs: [
        'إذا تغيّرت هذه الصفحة تغيّرًا مهمًا فسنغيّر الإصدار أعلاه، ومن يسجّل بعد ذلك يوافق على الإصدار الجديد.',
      ],
    },
  ],
}

const termsAr: Document = {
  title: 'شروط الاستخدام',
  updated: 'الإصدار 2026-12-31',
  intro: 'هذه قواعد استخدام SPLIT. بإنشاء حساب فإنك توافق عليها.',
  sections: [
    {
      heading: 'ما هو SPLIT',
      paragraphs: [
        'SPLIT أداة خاصة للعمل على الصوت: تعديله وإضافة المؤثرات، وتنقية الضوضاء، ومزج المقاطع ودمجها، وفصل الأغنية إلى أجزائها، وتحويل النص المكتوب إلى صوت. هو مفتوح للمدعوّين فقط، ومجاني ما دام قيد التجربة.',
      ],
    },
    {
      heading: 'ملفاتك مسؤوليتك',
      items: [
        'ارفع فقط ملفات يحق لك استخدامها: تسجيلاتك أنت، أو موسيقى وأصواتًا لديك حق تحريرها.',
        'لا تستخدم التعليق الصوتي لانتحال شخصية حقيقية أو لتضليل أحد.',
        'لا ترفع أي شيء مخالف للقانون، أو ينتهك حقوق نشر أو خصوصية أو حقوق أي شخص آخر.',
        'تحتفظ بكل حقوقك في ملفاتك. نحن نخزّنها ونعالجها فقط لنعطيك النتيجة المحرَّرة.',
      ],
    },
    {
      heading: 'الاستخدام العادل',
      items: [
        'لا تحاول تعطيل الخدمة أو إثقالها أو الالتفاف على حدودها أو أمانها.',
        'لا تنشر بيانات دخولك أو كود الدعوة علنًا.',
        'لكل حساب حدود: على عدد الملفات وحجمها، وطول الأغنية التي تُفصل، ومقدار ما تفصله أو تحوّله إلى صوت في اليوم. وقد تتغير، وقد تتوقف ميزة مكلفة حتى نهاية الشهر.',
        'إن شاركت حسابًا واحدًا مع أشخاص تثق بهم، فكلكم ترون كل ما فيه ويمكنكم حذفه، وتتقاسمون حدوده، وكلكم مسؤولون عما يُفعل به.',
      ],
    },
    {
      heading: 'الإيقاف والحذف',
      paragraphs: [
        'يستطيع من يدير SPLIT إيقاف حساب يخالف هذه القواعد أو حظره أو حذفه، وحذف الملفات المخالفة. ويمكنك حذف حسابك في أي وقت من صفحة الحساب.',
      ],
    },
    {
      heading: 'بلا ضمان',
      paragraphs: [
        'تُقدَّم الخدمة كما هي، دون وعد بأنها ستعمل دائمًا أو بأن شيئًا لن يضيع. احتفظ بنسخك الأصلية. وقد تتغير الخدمة أو تتوقف مؤقتًا أو نهائيًا.',
      ],
    },
    {
      heading: 'التغييرات',
      paragraphs: ['إذا تغيّرت هذه الشروط تغيّرًا مهمًا فسنغيّر الإصدار أعلاه.'],
    },
  ],
}

export const DOCUMENTS: Record<Language, { privacy: Document; terms: Document }> = {
  en: { privacy: privacyEn, terms: termsEn },
  ar: { privacy: privacyAr, terms: termsAr },
}
