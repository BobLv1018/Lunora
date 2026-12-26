import { spawnSync } from 'node:child_process'
import { existsSync, statSync } from 'node:fs'
import { dirname, join, delimiter } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = dirname(dirname(fileURLToPath(import.meta.url)))
const repo = 'BobLv1018/Lunora'
const url = 'https://github.com/' + repo + '.git'
const env = { ...process.env, GIT_TERMINAL_PROMPT: '0', GH_HOST: 'github.com', GH_PROMPT_DISABLED: '1' }
const local = join(root, '.local-tools')
if (existsSync(local)) env.PATH = local + delimiter + process.env.PATH

function run(exe, args, allowed = [0]) {
    const p = spawnSync(exe, args, { cwd: root, env, encoding: 'utf8', maxBuffer: 16777216, stdio: ['ignore','pipe','inherit'] })
    if (p.error || !allowed.includes(p.status)) throw Error(exe + ' 执行失败，请检查工具、授权、网络和上方提示。')
    return p.stdout.trimEnd()
}
const git = (...args) => run('git', args)
const online = (...args) => git('-c','credential.helper=','-c','credential.helper=!gh auth git-credential',...args)
function check(ok, message) { if (!ok) throw Error(message) }
function validatePaths(paths) {
    for (const file of paths.split('\0').filter(Boolean)) {
        check(!/(^|\/)(\.env[^/]*|\.local-tools|\.codex[^/]*|keystore|backups|dist|build|local\.properties|(?:signing|secrets|keystore)\.properties|google-services\.json|credentials.*\.json|id_(rsa|ed25519)|.*\.(pem|key|jks|keystore|p12|pfx|pk8|apk|aab|zip|db|log|har|hprof))($|\/)/i.test(file), '拒绝敏感或生成文件 ' + file)
    }
}
function scan(...args) {
    // Only property names belong in the template. Refuse even short values
    // that generic entropy-based scanners could miss.
    const versions = args.includes('--staged') ? [''] :
        git('rev-list',args.at(-1).split(' ').at(-1),'--','service-fields.properties').split('\n').filter(Boolean)
    for (const version of versions) {
        const template = git('show',version+':service-fields.properties')
        check(template.split(/\r?\n/).every(line=>/^[A-Z][A-Z0-9_]*=$/.test(line)),'服务字段模板只能保留空值。')
    }
    run('gitleaks', ['git','--redact=100','--no-banner','--ignore-gitleaks-allow','--max-archive-depth=1',...args,'.'])
}
function privateOnly() {
    for (const flag of [[],['--push']]) {
        const remote = git('remote','get-url',...flag,'--all','origin')
        check([url,url.slice(0,-4),'git@github.com:'+repo+'.git'].includes(remote), 'origin 地址或推送目标不符合预期，停止。')
    }
    const info = JSON.parse(run('gh',['repo','view',repo,'--json','visibility,nameWithOwner']))
    check(info.visibility === 'PRIVATE' && info.nameWithOwner === repo, '仅允许指定的 GitHub 私有仓库。')
}
function setup() {
    if (git('remote')) return privateOnly()
    check(run('gh',['api','user','--jq','.login']) === repo.split('/')[0], '请使用仓库所有者登录。')
    const owned = run('gh',['api','--paginate','user/repos?affiliation=owner&per_page=100','--jq','.[].full_name']).split(/\r?\n/)
    if (!owned.includes(repo)) {
        check(!owned.some(n=>/lunora|melox|lyrivane|lanyin|music|音乐/i.test(n.split('/')[1])), '存在相似仓库，需先人工核对归属。')
        run('gh',['repo','create',repo,'--private'])
    }
    check(run('gh',['repo','view',repo,'--json','visibility','--jq','.visibility'])==='PRIVATE','目标非私有，停止。')
    git('remote','add','origin',url)
    privateOnly()
}
function fetchMain(allowEmpty) {
    privateOnly()
    const refs = online('ls-remote','--refs','origin')
    if (!refs && allowEmpty) return ''
    check(refs.split('\n').some(line=>line.endsWith('\trefs/heads/main')), '远端缺少 main，停止。')
    online('fetch','--no-tags','origin','refs/heads/main:refs/remotes/origin/main')
    return git('rev-parse','origin/main')
}
function publish() {
    const base = fetchMain(true)
    const head = git('rev-parse','HEAD')
    if (head === base) return console.log('main 已同步', head)
    if (base) git('merge-base','--is-ancestor',base,head)
    const range = base ? base+'..'+head : head
    validatePaths(git('log','--format=','--name-only','--no-renames','-z','--diff-merges=first-parent',range))
    scan('--log-opts=--full-history --diff-merges=first-parent '+range)
    privateOnly()
    check(head === git('rev-parse','HEAD'), '检查期间 HEAD 已变动。')
    online('-c','push.followTags=false','push','--no-follow-tags','origin',head+':refs/heads/main')
    check(fetchMain(false)===head,'推送后远端发生变化。')
    git('branch','--set-upstream-to=origin/main','main')
    console.log('已同步',repo,head)
}
function main([action,message,sep,...files]) {
    check(git('branch','--show-current')==='main','当前不在 main，请先人工确认分支。')
    for (const name of ['MERGE_HEAD','CHERRY_PICK_HEAD','REVERT_HEAD','rebase-merge','rebase-apply','sequencer']) {
        check(!existsSync(git('rev-parse','--path-format=absolute','--git-path',name)), '存在未完成的 Git 操作。')
    }
    if (action==='setup') { setup(); return publish() }
    if (action==='push') return publish()
    if (action==='start') {
        const base=fetchMain(false)
        check(!git('status','--porcelain'), '有本机改动，已检查远端，未更新工作区。请先核对归属。')
        git('merge','--ff-only','--no-overwrite-ignore',base)
        check(git('rev-parse','HEAD')===base,'本地有未推送提交，请核查后执行 push。')
        return console.log('可开始开发',base)
    }
    if (action==='finish') {
        check(message?.trim() && sep==='--' && files.length, 'finish 需提供说明和明确的文件清单。')
        check(!git('diff','--cached','--name-only'), '暂存区已有改动，禁止自动混入。')
        for (const file of files) {
            const path = join(root,file)
            check(!existsSync(path) || statSync(path).isFile(),'请逐个指定文件，禁止添加目录。')
            check(git('ls-files','--others','--cached','--exclude-standard','-z','--',':(literal)'+file)===file+'\0','请提供未忽略的仓库相对路径，使用正斜杠。')
        }
        git('--literal-pathspecs','add','--',...files)
    }
    if (action==='finish' || action==='audit') {
        validatePaths(git('diff','--cached','--name-only','--no-renames','-z'))
        scan('--staged')
        if (action==='audit') return
        git('diff','--cached','--check')
        console.log(git('commit','-m',message))
        return publish()
    }
    throw Error('使用 start | finish "说明" -- 文件... | push | setup | audit')
}
try { main(process.argv.slice(2)) }
catch (e) { console.error('同步停止，保留本地工作。',e.message); process.exitCode=1 }
