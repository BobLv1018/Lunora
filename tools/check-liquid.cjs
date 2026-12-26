// Optional desktop regression test for the shader used by Android's RuntimeShader.
// Usage: node tools/check-liquid.cjs <path to canvaskit-wasm@0.40.0/bin/canvaskit.js>
const fs = require('node:fs')
const path = require('node:path')
const assert = require('node:assert/strict')
const kit = process.argv[2] ? require(path.resolve(process.argv[2])) : require('canvaskit-wasm')
const source = fs.readFileSync(path.resolve(__dirname,
    '../app/src/main/kotlin/com/lladlam/melox/ui/glass/LiquidOptics.kt'), 'utf8')
const sksl = source.match(/const val LiquidOpticsShader = """([\s\S]*?)"""/)[1]

async function main() {
    const sk = await kit()
    const effect = sk.RuntimeEffect.Make(sksl, error => { throw Error(error) })
    assert(effect)
    let count = 0
    for (const [w,h,r,density] of [[40,40,20,1], [120,120,60,2], [164,84,42,2], [720,150,48,3], [392,68,0,1]]) {
        const info = { width: w, height: h, colorType: sk.ColorType.RGBA_8888,
            alphaType: sk.AlphaType.Unpremul, colorSpace: sk.ColorSpace.SRGB }
        const output = sk.MakeSurface(w,h)
        const canvas = output.getCanvas()
        const pixels = new Uint8Array(w*h*4)
        for (const alpha of [0, 92, 255]) for (const dark of [true, false]) {
            for (let y=0; y<h; ++y) for (let x=0; x<w; ++x) {
                const k = dark ? 14+y/3 : 250-y/2
                pixels.set([k, k, y%8 < 4 ? 245 : 10, alpha], (y*w+x)*4)
            }
            const input = sk.MakeImage(info,pixels,w*4)
            const content = input.makeShaderOptions(sk.TileMode.Clamp, sk.TileMode.Clamp,
                sk.FilterMode.Linear, sk.MipmapMode.None)
            // Account for Skia's geometric coverage at the anti-aliased contour.
            const mask = new sk.Paint()
            mask.setAntiAlias(true)
            mask.setColor(sk.Color(255,255,255,alpha/255))
            const bounds = sk.RRectXY(sk.XYWHRect(0,0,w,h),r,r)
            canvas.clear(sk.TRANSPARENT)
            canvas.drawRRect(bounds,mask)
            output.flush()
            const reference = canvas.readPixels(0,0,info)
            mask.delete()
            for (const gain of [0, 1]) for (const pressure of [0, 1])
            for (const [coat,clarity,smoothing,text] of [[0,0,0,0],[.36,.22,.38,0],[1,1,1,1],[.6,.4,.9,-1]]) {
                const uniforms = Float32Array.from([w/2,h/2,r,r,r,r,0,-1,
                    density*9.5,.60,.48,gain, 1.2,.38,4,1.04, density,0, pressure,1,
                    coat,clarity,smoothing,text])
                const material = effect.makeShaderWithChildren(uniforms, [content])
                const paint = new sk.Paint()
                paint.setShader(material)
                paint.setAntiAlias(true)
                canvas.clear(sk.TRANSPARENT)
                canvas.drawRRect(bounds,paint)
                output.flush()
                const out = canvas.readPixels(0,0,info)
                assert.equal(out.length, pixels.length)
                const center = w/2
                let changed = 0
                for (let y=0; y<h; ++y) {
                    const i = (y*w+center)*4
                    assert(Math.abs(out[i+3]-reference[i+3]) <= 1, 'center line alpha changed ' + [w,h,r,alpha,y,out[i+3]])
                    if (alpha === 255) {
                        const diff = Math.abs(out[i+2]-pixels[i+2])
                        if (y < density*8 && diff > 4) ++changed
                        if (Math.abs(y-h/2)<3) {
                            if (!text) assert(diff < 2, 'center moved')
                            else if (text>0 && dark) assert(out[i]>pixels[i]+15, 'dark area behind dark text')
                            else if (text<0 && !dark) assert(out[i]<pixels[i]-15, 'light area behind white text')
                        }
                    }
                }
                if (alpha === 255) {
                    assert(changed > density, 'no refraction on edge')
                    if (r>0) assert.equal(out[3],0,'opaque square corner')
                }
                for (let i=3; i<out.length; i+=4) {
                    if (Math.abs(out[i]-reference[i]) > 1)
                        assert.fail('alpha changed ' + [w,h,r,alpha,i,out[i],reference[i]])
                }
                ++count
                paint.delete()
                material.delete()
            }
            content.delete()
            input.delete()
        }
        output.delete()
    }
    effect.delete()
    console.log('Skia lens cases passed: ' + count)
}

main().catch(error => {console.error(error);process.exitCode = 1})
