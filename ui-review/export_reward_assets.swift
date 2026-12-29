import CoreGraphics
import Foundation
import ImageIO

// Repair direct Figma raster exports without changing their visible illustration.
let inputDir = URL(fileURLWithPath: "/tmp")
let outputDir = URL(fileURLWithPath: CommandLine.arguments[1])
var pixels: [UInt8] = []
var width = 0
var height = 0

func load(_ name: String) throws -> CGImage {
    let url = inputDir.appendingPathComponent(name)
    guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
          let image = CGImageSourceCreateImageAtIndex(source, 0, nil) else {
        throw NSError(domain: "RewardAssets", code: 1, userInfo: [
            NSLocalizedDescriptionKey: "Cannot load \(url.path)",
        ])
    }
    return image
}

func decode(_ image: CGImage) throws {
    width = image.width
    height = image.height
    pixels = Array(repeating: 0, count: width * height * 4)
    guard let context = CGContext(
        data: &pixels, width: width, height: height, bitsPerComponent: 8,
        bytesPerRow: width * 4, space: CGColorSpaceCreateDeviceRGB(),
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    ) else { throw NSError(domain: "RewardAssets", code: 2) }
    context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
    if image.alphaInfo == .none {
        for i in stride(from: 3, to: pixels.count, by: 4) { pixels[i] = 255 }
    }
}

func isolateSilverStar(_ region: ClosedRange<Double>) throws -> CGImage? {
    let left = Int(Double(width) * region.lowerBound)
    let right = Int(Double(width) * region.upperBound)
    var minX = width
    var minY = height
    var maxX = -1
    var maxY = -1
    for y in 0..<height {
        for x in left..<right {
            let i = (y * width + x) * 4
            let r = Int(pixels[i])
            let a = Int(pixels[i + 3])
            if a > 45 && r > 175 && abs(r - Int(pixels[i + 1])) < 14 && abs(r - Int(pixels[i + 2])) < 14 {
                minX = min(minX, x)
                minY = min(minY, y)
                maxX = max(maxX, x)
                maxY = max(maxY, y)
            }
        }
    }
    guard maxX >= minX else { return nil }
    let boundsW = maxX - minX + 1
    let boundsH = maxY - minY + 1
    let side = max(boundsW, boundsH)
    let x0 = (minX + maxX - side) / 2
    let y0 = (minY + maxY - side) / 2
    guard let context = CGContext(
        data: nil, width: side, height: side, bitsPerComponent: 8,
        bytesPerRow: side * 4, space: CGColorSpaceCreateDeviceRGB(),
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    ) else { return nil }
    context.clear(CGRect(x: 0, y: 0, width: side, height: side))
    for y in y0..<(y0 + side) {
        for x in x0..<(x0 + side) where x >= 0 && y >= 0 && x < width && y < height {
            let i = (y * width + x) * 4
            let r = Int(pixels[i])
            let a = Int(pixels[i + 3])
            if a > 14 && r > 155 && abs(r - Int(pixels[i + 1])) < 16 && abs(r - Int(pixels[i + 2])) < 16 {
                // Silver stars blend white over the dark modal scrim.
                let alpha = CGFloat(min(255, Int(a * 5 / 4))) / 255.0
                context.setFillColor(red: 1, green: 1, blue: 1, alpha: alpha)
                context.fill(CGRect(x: x - x0, y: side - (y - y0) - 1, width: 1, height: 1))
            }
        }
    }
    print("Star region: \(minX), \(minY), \(maxX), \(maxY), extracted \(side)x\(side)")
    return context.makeImage()
}

func crop(_ image: CGImage, _ left: Double, _ top: Double, _ right: Double, _ bottom: Double) -> CGImage? {
    let x0 = Int(Double(width) * left), y0 = Int(Double(height) * top)
    let w = Int(Double(width) * (right - left)), h = Int(Double(height) * (bottom - top))
    return image.cropping(to: CGRect(x: x0, y: y0, width: w, height: h))
}

func write(_ image: CGImage, _ name: String) throws {
    let path = outputDir.appendingPathComponent(name).appendingPathExtension("png")
    guard let destination = CGImageDestinationCreateWithURL(path as CFURL, "public.png" as CFString, 1, nil) else {
        throw NSError(domain: "RewardAssets", code: 3)
    }
    CGImageDestinationAddImage(destination, image, nil)
    guard CGImageDestinationFinalize(destination) else { throw NSError(domain: "RewardAssets", code: 4) }
}

do {
    try FileManager.default.createDirectory(at: outputDir, withIntermediateDirectories: true)
    let ribbon = try load("figma_reward_raw2.png")
    try write(ribbon, "new_user_reward_ribbon")
    try decode(ribbon)
    guard let large = try isolateSilverStar(0.04...0.18),
          let small = try isolateSilverStar(0.82...0.97) else {
        throw NSError(domain: "RewardAssets", code: 5)
    }
    try write(large, "new_user_reward_star_large")
    try write(small, "new_user_reward_star_small")

    let closeImage = try load("figma_reward_close_render.png")
    try write(closeImage, "new_user_reward_close")

    let moneyImage = try load("figma_reward_money.png")
    try decode(moneyImage)
    guard let money = crop(moneyImage, 0.008, 0.17, 0.997, 0.987) else {
        throw NSError(domain: "RewardAssets", code: 6)
    }
    try write(money, "new_user_reward_money")

    let lightImage = try load("figma_reward_light.png")
    try decode(lightImage)
    guard let light = crop(lightImage, 0, 0.39, 1, 1) else {
        throw NSError(domain: "RewardAssets", code: 7)
    }
    try write(light, "new_user_reward_light")
    print("Reward raster assets written to \(outputDir.path)")
} catch {
    fputs("\(error)\n", stderr)
    exit(1)
}
