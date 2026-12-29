import {
    Car,
    ShoppingCart,
    ShoppingBag,
    House,
    Utensils,
    Cross,
    CreditCard,
    BriefcaseBusiness,
    GraduationCap,
    Gamepad2,
    Tv,
    PiggyBank,
    Plane,
    Coffee,
    Receipt,
    PawPrint,
    Fuel,
    CircleParking,
    Shirt,
    Wrench,
    Wifi,
    Gift,
    Smartphone,
    type LucideIcon,
} from 'lucide-react';

export const CATEGORY_ICONS_LIST: Array<{ value: string; icon: LucideIcon; label: string }> = [
    { value: 'restaurant', icon: Utensils, label: 'Comida / Restaurantes' },
    { value: 'shopping_cart', icon: ShoppingCart, label: 'Supermercado' },
    { value: 'directions_car', icon: Car, label: 'Transporte / Vehículo' },
    { value: 'local_gas_station', icon: Fuel, label: 'Gasolina / Combustible' },
    { value: 'local_parking', icon: CircleParking, label: 'Parking / Estacionamiento' },
    { value: 'home', icon: House, label: 'Hogar / Vivienda' },
    { value: 'sports_esports', icon: Gamepad2, label: 'Ocio / Videojuegos' },
    { value: 'local_hospital', icon: Cross, label: 'Salud / Farmacia' },
    { value: 'school', icon: GraduationCap, label: 'Educación / Cursos' },
    { value: 'checkroom', icon: Shirt, label: 'Ropa / Moda' },
    { value: 'shopping_bag', icon: ShoppingBag, label: 'Tiendas / Compras' },
    { value: 'subscriptions', icon: Tv, label: 'Suscripciones / Streaming' },
    { value: 'receipt', icon: Receipt, label: 'Facturas / Recibos' },
    { value: 'work', icon: BriefcaseBusiness, label: 'Trabajo / Nómina' },
    { value: 'savings', icon: PiggyBank, label: 'Ahorro / Inversión' },
    { value: 'flight', icon: Plane, label: 'Viajes / Vuelos' },
    { value: 'coffee', icon: Coffee, label: 'Cafeterías / Bares' },
    { value: 'pets', icon: PawPrint, label: 'Mascotas' },
    { value: 'smartphone', icon: Smartphone, label: 'Telefonía / Móvil' },
    { value: 'wifi', icon: Wifi, label: 'Internet / Conectividad' },
    { value: 'build', icon: Wrench, label: 'Mantenimiento / Taller' },
    { value: 'gift', icon: Gift, label: 'Regalos / Donaciones' },
    { value: 'credit_card', icon: CreditCard, label: 'Tarjeta / General' },
];

export const getCategoryIconComponent = (iconName?: string | null, fallbackName?: string | null): LucideIcon => {
    const raw = (iconName || '').trim().toLowerCase();
    
    // Direct matches
    if (raw === 'restaurant' || raw === 'food' || raw === 'utensils') return Utensils;
    if (raw === 'shopping_cart' || raw === 'cart' || raw === 'super') return ShoppingCart;
    if (raw === 'directions_car' || raw === 'car' || raw === 'transport') return Car;
    if (raw === 'local_gas_station' || raw === 'fuel' || raw === 'gas') return Fuel;
    if (raw === 'local_parking' || raw === 'parking') return CircleParking;
    if (raw === 'home' || raw === 'house' || raw === 'vivienda') return House;
    if (raw === 'sports_esports' || raw === 'game' || raw === 'ocio' || raw === 'leisure') return Gamepad2;
    if (raw === 'local_hospital' || raw === 'health' || raw === 'salud' || raw === 'cross') return Cross;
    if (raw === 'school' || raw === 'education' || raw === 'educacion') return GraduationCap;
    if (raw === 'checkroom' || raw === 'shirt' || raw === 'clothing' || raw === 'ropa') return Shirt;
    if (raw === 'shopping_bag' || raw === 'tienda') return ShoppingBag;
    if (raw === 'subscriptions' || raw === 'tv' || raw === 'streaming') return Tv;
    if (raw === 'receipt' || raw === 'factura' || raw === 'recibo') return Receipt;
    if (raw === 'work' || raw === 'salary' || raw === 'nomina') return BriefcaseBusiness;
    if (raw === 'savings' || raw === 'ahorro') return PiggyBank;
    if (raw === 'flight' || raw === 'viaje') return Plane;
    if (raw === 'coffee' || raw === 'cafe') return Coffee;
    if (raw === 'pets' || raw === 'mascota') return PawPrint;
    if (raw === 'smartphone' || raw === 'movil') return Smartphone;
    if (raw === 'wifi' || raw === 'internet') return Wifi;
    if (raw === 'build' || raw === 'wrench') return Wrench;
    if (raw === 'gift' || raw === 'regalo') return Gift;
    if (raw === 'credit_card') return CreditCard;

    // Fallback matching by name
    const name = (fallbackName || '').toLowerCase();
    if (name.includes('gasolin') || name.includes('combustible')) return Fuel;
    if (name.includes('parking') || name.includes('aparcamiento')) return CircleParking;
    if (name.includes('coche') || name.includes('transport') || name.includes('peaje') || name.includes('taxi')) return Car;
    if (name.includes('super') || name.includes('compra') || name.includes('mercadona') || name.includes('carrefour') || name.includes('lidl') || name.includes('dia')) return ShoppingCart;
    if (name.includes('restauran') || name.includes('comida') || name.includes('cena') || name.includes('bar') || name.includes('alimenta')) return Utensils;
    if (name.includes('ropa') || name.includes('moda') || name.includes('zara') || name.includes('tienda')) return Shirt;
    if (name.includes('ocio') || name.includes('juego') || name.includes('cine') || name.includes('steam')) return Gamepad2;
    if (name.includes('salud') || name.includes('farmacia') || name.includes('medic') || name.includes('dentist') || name.includes('hospital')) return Cross;
    if (name.includes('hogar') || name.includes('vivienda') || name.includes('casa') || name.includes('alquiler') || name.includes('hipoteca')) return House;
    if (name.includes('educaci') || name.includes('curso') || name.includes('colegio') || name.includes('universidad')) return GraduationCap;
    if (name.includes('suscrip') || name.includes('netflix') || name.includes('spotify') || name.includes('hbo') || name.includes('prime')) return Tv;
    if (name.includes('nomina') || name.includes('sueldo') || name.includes('trabajo')) return BriefcaseBusiness;
    if (name.includes('ahorro') || name.includes('inversion') || name.includes('ingreso')) return PiggyBank;
    if (name.includes('recibo') || name.includes('factura') || name.includes('luz') || name.includes('agua') || name.includes('gas')) return Receipt;

    return CreditCard;
};
