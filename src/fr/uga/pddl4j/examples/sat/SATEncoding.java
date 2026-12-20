package fr.uga.pddl4j.examples.sat;

import fr.uga.pddl4j.plan.Plan;
import fr.uga.pddl4j.plan.SequentialPlan;
import fr.uga.pddl4j.problem.Problem;
import org.sat4j.core.Vec;
import org.sat4j.core.VecInt;
import org.sat4j.specs.IVecInt;

import fr.uga.pddl4j.problem.operator.Condition;
import fr.uga.pddl4j.util.BitVector;

/**
 * Encoding of a planning problem into a SAT formula (CNF), and decoding of a
 * model of this formula into a plan.
 *
 * <p>
 * The formula for a plan of maximum size n must be satisfiable if and only if
 * there is a plan of at most n steps. Each fluent at each time step and each
 * action at each time step must be represented by a SAT variable.
 * </p>
 *
 * <p>
 * SAT4J reminders:
 * </p>
 * <ul>
 * <li>a variable is a strictly positive integer (1, 2, 3, ...): 0 is not a
 * valid variable;</li>
 * <li>a literal is a variable x (x is true) or its opposite -x (x is false);</li>
 * <li>a clause is an IVecInt: new VecInt(new int[] {x, -y, z}) means
 * (x OR NOT y OR z);</li>
 * <li>add a clause to the formula with: clauses.push(new VecInt(new int[] {...}));</li>
 * <li>a model returned by the solver is an int[] containing, for each variable
 * v, v if v is true and -v if v is false.</li>
 * </ul>
 *
 * <p>
 * See {@link Helpers} to know how to access the fluents, the actions, the
 * initial state and the goal of the problem.
 * </p>
 *
 * <p>
 * An implication becomes a clause with: (A -&gt; B) == (NOT A OR B).
 * </p>
 *
 * <p>
 * Numbering (F fluents, A actions, n steps):
 * </p>
 * <ul>
 * <li>fluent f at step t: t * F + f + 1;</li>
 * <li>action a at step t: (n + 1) * F + t * A + a + 1.</li>
 * </ul>
 * <pre>
 *   Example with F = 3, A = 2, n = 2:
 *   fluents at step 0: 1, 2, 3
 *   fluents at step 1: 4, 5, 6
 *   fluents at step 2: 7, 8, 9
 *   actions at step 0: 10, 11
 *   actions at step 1: 12, 13
 * </pre>
 *
 * <p>
 * TODO (students): complete all the methods of this class.
 * </p>
 */
public class SATEncoding {

    /**
     * The problem to encode.
     */
    private final Problem problem;

    /**
     * The number of fluents.
     */
    private final int nbFluents;

    /**
     * The number of actions.
     */
    private final int nbActions;

    /**
     * Creates the encoding of a problem.
     *
     * @param problem the problem to encode.
     */
    public SATEncoding(Problem problem) {
        // Keep the problem
        this.problem = problem;
        // Count the fluents
        this.nbFluents = problem.getFluents().size();
        // Count the actions
        this.nbActions = problem.getActions().size();
    }

    /**
     * Returns the SAT variable of the fluent f at step t.
     *
     * @param f the fluent.
     * @param t the step.
     * @return the variable.
     */
    private int fluentVar(int f, int t) {
        // The fluents are stored step by step
        return t * nbFluents + f + 1;
    }

    /**
     * Returns the SAT variable of the action a at step t (between state t and
     * state t + 1).
     *
     * @param a        the action.
     * @param t        the step.
     * @param sizePlan the maximum size of the plan.
     * @return the variable.
     */
    private int actionVar(int a, int t, int sizePlan) {
        // The actions come after all the fluents
        return (sizePlan + 1) * nbFluents + t * nbActions + a + 1;
    }

    /**
     * Adds a clause to the formula.
     *
     * @param clauses  the formula.
     * @param literals the literals of the clause.
     */
    private static void addClause(Vec<IVecInt> clauses, int... literals) {
        clauses.push(new VecInt(literals));
    }

    // ==================================================================================
    // VARIABLES OF THE FORMULA
    // ==================================================================================

    /**
     * Returns the number of variables of the formula for a plan of maximum size
     * sizePlan (used to initialize the SAT solver).
     *
     * @param sizePlan the maximum size of the plan.
     * @return the number of variables.
     */
    public int getNumberOfVariables(int sizePlan) {
        // (n + 1) states of fluents + n steps of actions
        return (sizePlan + 1) * nbFluents + sizePlan * nbActions;
    }

    // ==================================================================================
    // ENCODING
    // ==================================================================================

    /**
     * Encodes the initial state.
     *
     * @param clauses the formula to which the clauses are added.
     */
    private void encodeInitialState(Vec<IVecInt> clauses) {
        // Fluents that are true at the beginning
        BitVector init = problem.getInitialState().getPositiveFluents();
        // For each fluent
        for (int f = 0; f < nbFluents; f++) {
            // True if it is in the initial state, false otherwise (closed world)
            addClause(clauses, init.get(f) ? fluentVar(f, 0) : -fluentVar(f, 0));
        }
    }

    /**
     * Encodes the goal.
     *
     * @param sizePlan the maximum size of the plan.
     * @param clauses  the formula to which the clauses are added.
     */
    private void encodeGoal(int sizePlan, Vec<IVecInt> clauses) {
        // The goal of the problem
        Condition goal = problem.getGoal();
        // Fluents that must be true at the end
        for (int f : Helpers.getFluentIndices(goal.getPositiveFluents())) {
            addClause(clauses, fluentVar(f, sizePlan));
        }
        // Fluents that must be false at the end (rare)
        for (int f : Helpers.getFluentIndices(goal.getNegativeFluents())) {
            addClause(clauses, -fluentVar(f, sizePlan));
        }
        // The other fluents are left free
    }

    /**
     * Encodes the actions: their preconditions and their effects.
     *
     * @param sizePlan the maximum size of the plan.
     * @param clauses  the formula to which the clauses are added.
     */
    private void encodeActions(int sizePlan, Vec<IVecInt> clauses) {
        // TODO
    }

    /**
     * Encodes the explanatory frame axioms: if a fluent changes its value between
     * two consecutive time steps, an action that can cause this change was
     * executed.
     *
     * @param sizePlan the maximum size of the plan.
     * @param clauses  the formula to which the clauses are added.
     */
    private void encodeFrameAxioms(int sizePlan, Vec<IVecInt> clauses) {
        // TODO
    }

    /**
     * Encodes the mutual exclusion of the actions: at most one action is executed
     * at each time step.
     *
     * @param sizePlan the maximum size of the plan.
     * @param clauses  the formula to which the clauses are added.
     */
    private void encodeActionMutex(int sizePlan, Vec<IVecInt> clauses) {
        // TODO
    }

    /**
     * Encodes the problem into a CNF formula that is satisfiable if and only if
     * there is a plan of at most sizePlan steps.
     *
     * @param sizePlan the maximum size of the plan.
     * @return the clauses of the formula.
     */
    public Vec<IVecInt> encode(int sizePlan) {
        // Empty formula
        Vec<IVecInt> clauses = new Vec<>();
        // Add each part
        encodeInitialState(clauses);
        encodeGoal(sizePlan, clauses);
        encodeActions(sizePlan, clauses);
        encodeFrameAxioms(sizePlan, clauses);
        encodeActionMutex(sizePlan, clauses);
        return clauses;
    }

    // ==================================================================================
    // DECODING
    // ==================================================================================

    /**
     * Builds the plan from a model of the formula.
     * Use plan.add(timeStep, action) to add an action to the plan.
     *
     * @param model    the model returned by the SAT solver.
     * @param sizePlan the maximum size of the plan.
     * @return the plan.
     */
    public Plan decode(int[] model, int sizePlan) {
        // Empty plan
        Plan plan = new SequentialPlan();
        // TODO
        return plan;
    }
}
