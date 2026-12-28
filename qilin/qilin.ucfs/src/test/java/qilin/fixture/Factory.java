package qilin.fixture;

public class Factory {
    public abstract static class Shape {
        public final Object field;
        public Shape(){ field=new Object(); }
        public abstract Object value();
    }
    public static class Circle extends Shape {
        public Circle(){}
        public Object value(){return field;}
    }
    public static class Square extends Shape {
        public Square(){}
        public Object value(){return field;}
    }
    public static class NeedsArg extends Shape {
        public NeedsArg(int x){}
        public Object value(){return null;}
    }
    static Shape first(Shape prototype) throws Exception {
        Shape fresh = prototype.getClass().newInstance();
        if (fresh == prototype) throw new AssertionError();
        return fresh;
    }
    static Shape second(Shape prototype) throws Exception {
        Shape fresh = prototype.getClass().newInstance();
        if (fresh == prototype) throw new AssertionError();
        return fresh;
    }
    static Object inspect(Shape shape){return shape.value();}
    public static void main(String[] args) throws Exception {
        Shape prototype=args.length==0?new Circle():new Square();
        Shape a=first(prototype);
        Shape b=second(prototype);
        if(a==b || a==prototype || b==prototype || inspect(a)==null || inspect(b)==null)throw new AssertionError();
        try {
            first(new NeedsArg(1));
            throw new AssertionError();
        } catch (InstantiationException expected) {
            System.out.println("OK "+prototype.getClass().getName());
        }
    }
}
